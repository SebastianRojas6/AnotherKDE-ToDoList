# Shared copy in Supabase

The widget and the Android app each keep their own SQLite history and exchange changes
through two functions in a Supabase project. Nothing depends on the desktop being on.

## Set up a project

1. Create a free project at [supabase.com](https://supabase.com).
2. Apply the migration, either in **SQL Editor** (paste `migrations/0001_sync.sql` and run it) or with `psql`:

   ```bash
   psql "postgresql://postgres:<password>@db.<project>.supabase.co:5432/postgres" -1 -f supabase/migrations/0001_sync.sql
   ```

3. In **Authentication → Sign In / Providers**, keep **Email** enabled. If **Confirm email** stays on,
   a new account must open the link in its email before signing in.
4. In **Project Settings → API Keys**, copy the project URL and the **anon** (or **publishable**) key.
   Never use the `service_role` or secret key in the widget or the app.

## How it works

- `tasks` and `task_titles` mirror the local tables, with a UUID per task. Row Level Security lets each
  account read only its own rows; clients cannot write to the tables directly.
- `push_changes(p_tasks, p_titles)` merges pending rows: the earliest creation and deletion win, the
  newest completion change wins, and for each title the newest write wins.
- `pull_changes(p_since)` returns every row whose `server_seq` is greater than the client's cursor,
  and the new cursor.
