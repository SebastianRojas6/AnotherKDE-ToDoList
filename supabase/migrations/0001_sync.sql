-- Shared copy of the "Hoy" history. Each device keeps its own SQLite database
-- and exchanges changes through push_changes() and pull_changes().
--
-- Merge rules (the widget and the Android app apply the same ones locally):
--   created_day    earliest wins
--   deleted_day    earliest non-null wins (a deletion is never undone)
--   completed_day  the side with the newest status_at wins
--   task_titles    per (task, from_day), the newest updated_at wins
-- Days are local calendar days. Timestamps are client milliseconds since the epoch.

create sequence public.sync_seq;

create table public.tasks (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    created_day date not null,
    completed_day date,
    deleted_day date,
    -- When completed_day last changed.
    status_at bigint not null default 0,
    server_seq bigint not null default nextval('public.sync_seq')
);

create table public.task_titles (
    task_id uuid not null references public.tasks (id) on delete cascade,
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    from_day date not null,
    title text not null check (length(title) between 1 and 1000),
    updated_at bigint not null default 0,
    server_seq bigint not null default nextval('public.sync_seq'),
    primary key (task_id, from_day)
);

create index tasks_user_seq on public.tasks (user_id, server_seq);
create index task_titles_user_seq on public.task_titles (user_id, server_seq);

-- A row gets a new sequence number only when its content changes, so pull_changes()
-- returns exactly what changed since a client's cursor.
create function public.bump_server_seq() returns trigger
language plpgsql set search_path = '' as $$
begin
    if tg_op = 'INSERT' or new is distinct from old then
        new.server_seq := nextval('public.sync_seq');
    end if;
    return new;
end;
$$;

create trigger tasks_bump before insert or update on public.tasks
    for each row execute function public.bump_server_seq();
create trigger task_titles_bump before insert or update on public.task_titles
    for each row execute function public.bump_server_seq();

alter table public.tasks enable row level security;
alter table public.task_titles enable row level security;

-- Clients read their own rows (Realtime needs this) and write only through push_changes().
create policy "read own tasks" on public.tasks
    for select to authenticated using (user_id = (select auth.uid()));
create policy "read own titles" on public.task_titles
    for select to authenticated using (user_id = (select auth.uid()));

revoke all on public.tasks, public.task_titles from anon, authenticated;
grant select on public.tasks, public.task_titles to authenticated;

-- Pushes and pulls of one account run one at a time. A pull then never sees a
-- higher sequence number while a lower one is still uncommitted.
create function public.lock_account(account uuid) returns void
language sql set search_path = '' as $$
    select pg_advisory_xact_lock(hashtextextended(account::text, 0));
$$;

create function public.push_changes(p_tasks jsonb default '[]', p_titles jsonb default '[]')
returns void
language plpgsql security definer set search_path = '' as $$
declare
    account uuid := auth.uid();
begin
    if account is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    perform public.lock_account(account);

    insert into public.tasks as t (id, user_id, created_day, completed_day, deleted_day, status_at)
    select r.id, account, r.created_day, r.completed_day, r.deleted_day, coalesce(r.status_at, 0)
    from jsonb_to_recordset(coalesce(p_tasks, '[]')) as r(
        id uuid, created_day date, completed_day date, deleted_day date, status_at bigint)
    on conflict (id) do update set
        created_day = least(t.created_day, excluded.created_day),
        deleted_day = case
            when t.deleted_day is null then excluded.deleted_day
            when excluded.deleted_day is null then t.deleted_day
            else least(t.deleted_day, excluded.deleted_day) end,
        completed_day = case when excluded.status_at > t.status_at
            then excluded.completed_day else t.completed_day end,
        status_at = greatest(t.status_at, excluded.status_at)
    where t.user_id = account;

    insert into public.task_titles as t (task_id, user_id, from_day, title, updated_at)
    select r.task_id, account, r.from_day, r.title, coalesce(r.updated_at, 0)
    from jsonb_to_recordset(coalesce(p_titles, '[]')) as r(
        task_id uuid, from_day date, title text, updated_at bigint)
    where exists (select 1 from public.tasks where id = r.task_id and user_id = account)
    on conflict (task_id, from_day) do update set
        title = case when excluded.updated_at > t.updated_at then excluded.title else t.title end,
        updated_at = greatest(t.updated_at, excluded.updated_at)
    where t.user_id = account;
end;
$$;

-- Everything that changed after p_since, and the cursor to pass next time.
create function public.pull_changes(p_since bigint default 0)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    account uuid := auth.uid();
    result jsonb;
begin
    if account is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    perform public.lock_account(account);

    select jsonb_build_object(
        'cursor', greatest(
            p_since,
            (select max(server_seq) from public.tasks where user_id = account and server_seq > p_since),
            (select max(server_seq) from public.task_titles where user_id = account and server_seq > p_since)),
        'tasks', coalesce((
            select jsonb_agg(jsonb_build_object(
                'id', id, 'created_day', created_day, 'completed_day', completed_day,
                'deleted_day', deleted_day, 'status_at', status_at) order by created_day, server_seq)
            from public.tasks where user_id = account and server_seq > p_since), '[]'),
        'titles', coalesce((
            select jsonb_agg(jsonb_build_object(
                'task_id', task_id, 'from_day', from_day, 'title', title, 'updated_at', updated_at)
                order by server_seq)
            from public.task_titles where user_id = account and server_seq > p_since), '[]'))
    into result;
    return result;
end;
$$;

revoke execute on function public.push_changes(jsonb, jsonb), public.pull_changes(bigint),
    public.lock_account(uuid), public.bump_server_seq() from public, anon, authenticated;
grant execute on function public.push_changes(jsonb, jsonb), public.pull_changes(bigint) to authenticated;

-- The Android app listens here to pull as soon as the desktop changes something.
alter publication supabase_realtime add table public.tasks, public.task_titles;
