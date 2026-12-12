#include "taskstore.h"

#include <QDateTime>
#include <QDir>
#include <QFileInfo>
#include <QRegularExpression>
#include <QSaveFile>
#include <QSqlError>
#include <QSqlQuery>
#include <QStandardPaths>
#include <QUuid>

#include <algorithm>

using namespace Qt::StringLiterals;

namespace
{
QString singleLine(const QString &title)
{
    static const QRegularExpression lineBreaks(u"[\\r\\n\\x{0085}\\x{2028}\\x{2029}]+"_s);
    return QString(title).replace(lineBreaks, u" "_s).trimmed();
}

QString markdownTitle(const QString &title)
{
    QString text;
    for (const QChar ch : title) {
        if (u"\\[]*_`~<>"_s.contains(ch)) {
            text += u'\\';
        }
        text += ch;
    }
    return text;
}

qint64 nowMs()
{
    return QDateTime::currentMSecsSinceEpoch();
}

// Local days are Julian day numbers; the server uses ISO dates.
QJsonValue isoDay(const QVariant &julianDay)
{
    return julianDay.isNull() ? QJsonValue() : QJsonValue(QDate::fromJulianDay(julianDay.toLongLong()).toString(Qt::ISODate));
}

std::optional<qint64> julianDay(const QJsonValue &iso)
{
    const QDate date = QDate::fromString(iso.toString(), Qt::ISODate);
    return date.isValid() ? std::optional<qint64>(date.toJulianDay()) : std::nullopt;
}

QVariant nullable(std::optional<qint64> value)
{
    return value ? QVariant(*value) : QVariant(QMetaType::fromType<qint64>());
}

std::optional<qint64> earliest(std::optional<qint64> a, std::optional<qint64> b)
{
    if (!a || !b) {
        return a ? a : b;
    }
    return std::min(*a, *b);
}

std::optional<qint64> optionalDay(const QVariant &value)
{
    return value.isNull() ? std::nullopt : std::optional<qint64>(value.toLongLong());
}
}

TaskStore::TaskStore(QObject *parent)
    : TaskStore(QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation)
                    + u"/plasma-hoy/historial.sqlite3"_s, QDate::currentDate, parent)
{
}

TaskStore::TaskStore(const QString &path, std::function<QDate()> today, QObject *parent)
    : QObject(parent)
    , m_today(std::move(today))
    , m_db(QSqlDatabase::addDatabase(u"QSQLITE"_s, QUuid::createUuid().toString()))
{
    m_db.setDatabaseName(path);
    m_db.setConnectOptions(u"QSQLITE_BUSY_TIMEOUT=1000"_s);
    // Another widget or plasmawindowed can commit to the same database.
    connect(&m_watcher, &QFileSystemWatcher::fileChanged, this, &TaskStore::changed);
}

TaskStore::~TaskStore()
{
    const QString name = m_db.connectionName();
    m_db.close();
    m_db = {};
    QSqlDatabase::removeDatabase(name);
}

bool TaskStore::fail(const QString &message)
{
    Q_EMIT errorOccurred(message);
    return false;
}

bool TaskStore::execute(QSqlQuery &query, const QString &statement, const QVariantList &values)
{
    if (!query.prepare(statement)) {
        return fail(u"No se pudo preparar la consulta: "_s + query.lastError().text());
    }
    for (const auto &value : values) {
        query.addBindValue(value);
    }
    return query.exec() || fail(u"No se pudo acceder al historial: "_s + query.lastError().text());
}

bool TaskStore::transaction(const std::function<bool(QSqlQuery &)> &operation)
{
    QSqlQuery query(m_db);
    if (!query.exec(u"BEGIN IMMEDIATE"_s)) {
        return fail(u"No se pudo iniciar la escritura: "_s + query.lastError().text());
    }
    const bool success = operation(query);
    query.finish();
    if (success && m_db.commit()) {
        return true;
    }
    const QString error = m_db.lastError().text();
    m_db.rollback();
    return success ? fail(u"No se pudieron guardar los cambios: "_s + error) : false;
}

bool TaskStore::ensureOpen()
{
    if (m_ready) {
        return true;
    }
    if (!QDir().mkpath(QFileInfo(m_db.databaseName()).absolutePath()) || !m_db.open()) {
        return fail(u"No se pudo abrir el historial en %1. %2"_s.arg(m_db.databaseName(), m_db.lastError().text()));
    }
    QSqlQuery setup(m_db);
    if (!execute(setup, u"PRAGMA foreign_keys = ON"_s)) {
        return false;
    }
    m_ready = transaction([this](QSqlQuery &query) {
        if (!execute(query, u"PRAGMA user_version"_s) || !query.next()) {
            return false;
        }
        const int version = query.value(0).toInt();
        query.finish();
        if (version == 2) {
            return true;
        }
        if (version > 2) {
            return fail(u"Este historial pertenece a una versión más reciente de Hoy."_s);
        }
        if (version == 0
            && !(execute(query, u"CREATE TABLE tasks (id INTEGER PRIMARY KEY, created_day INTEGER NOT NULL,"
                                 " completed_day INTEGER, deleted_day INTEGER)"_s)
                 && execute(query, u"CREATE TABLE task_titles (task_id INTEGER NOT NULL REFERENCES tasks(id),"
                                    " from_day INTEGER NOT NULL, title TEXT NOT NULL,"
                                    " PRIMARY KEY (task_id, from_day)) WITHOUT ROWID"_s))) {
            return false;
        }
        // Version 2 adds what synchronization needs: a global ID per task, when its
        // completion last changed, and a counter of changes not yet sent ("dirty").
        // Existing history is kept and becomes pending, so the first sync uploads it.
        return execute(query, u"ALTER TABLE tasks ADD COLUMN uuid TEXT NOT NULL DEFAULT ''"_s)
            && execute(query, u"ALTER TABLE tasks ADD COLUMN status_at INTEGER NOT NULL DEFAULT 0"_s)
            && execute(query, u"ALTER TABLE tasks ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1"_s)
            && execute(query, uR"(UPDATE tasks SET uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4'
                                  || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', 1 + abs(random()) % 4, 1)
                                  || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))))"_s)
            && execute(query, u"CREATE UNIQUE INDEX tasks_uuid ON tasks(uuid)"_s)
            && execute(query, u"ALTER TABLE task_titles ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0"_s)
            && execute(query, u"ALTER TABLE task_titles ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1"_s)
            && execute(query, u"CREATE TABLE sync_state (key TEXT PRIMARY KEY, value) WITHOUT ROWID"_s)
            && execute(query, u"PRAGMA user_version = 2"_s);
    });
    if (m_ready) {
        m_watcher.addPath(m_db.databaseName());
    }
    return m_ready;
}

bool TaskStore::readDay(const QDate &date, QVariantList &rows)
{
    if (!date.isValid() || date > m_today()) {
        return fail(u"Elige una fecha válida, de hoy o anterior."_s);
    }
    if (!ensureOpen()) {
        return false;
    }
    QSqlQuery query(m_db);
    // Completion includes its day; deletion excludes its day. An unchanged
    // open task covers any number of days without creating a daily record.
    if (!execute(query, uR"(
        WITH selected(day) AS (VALUES (?))
        SELECT t.id,
               (SELECT title FROM task_titles
                WHERE task_id = t.id AND from_day <= selected.day
                ORDER BY from_day DESC LIMIT 1),
               t.completed_day = selected.day
        FROM tasks AS t CROSS JOIN selected
        WHERE t.created_day <= selected.day
          AND (t.completed_day IS NULL OR t.completed_day >= selected.day)
          AND (t.deleted_day IS NULL OR t.deleted_day > selected.day)
        ORDER BY t.id
    )"_s, {date.toJulianDay()})) {
        return false;
    }
    while (query.next()) {
        rows.append(QVariantMap{{u"taskId"_s, query.value(0)}, {u"title"_s, query.value(1)}, {u"done"_s, query.value(2).toBool()}});
    }
    return !query.lastError().isValid() || fail(u"No se pudo leer la lista: "_s + query.lastError().text());
}

QVariantList TaskStore::tasksForDay(const QString &isoDate)
{
    QVariantList rows;
    if (!readDay(QDate::fromString(isoDate, Qt::ISODate), rows)) {
        return {};
    }
    return rows;
}

QVariantList TaskStore::daySummaries(const QString &fromIso, const QString &toIso)
{
    const QDate from = QDate::fromString(fromIso, Qt::ISODate);
    QDate to = QDate::fromString(toIso, Qt::ISODate);
    if (!from.isValid() || !to.isValid() || from > to || from.daysTo(to) > 366) {
        fail(u"Elige un rango de fechas válido."_s);
        return {};
    }
    to = std::min(to, m_today());
    if (from > to || !ensureOpen()) {
        return {};
    }
    QSqlQuery query(m_db);
    // Same visibility rules as readDay(), counted for every day of the range.
    if (!execute(query, uR"(
        WITH RECURSIVE days(day) AS (
            SELECT ? UNION ALL SELECT day + 1 FROM days WHERE day < ?
        )
        SELECT days.day, COUNT(t.id), COALESCE(SUM(t.completed_day = days.day), 0)
        FROM days LEFT JOIN tasks AS t
          ON t.created_day <= days.day
         AND (t.completed_day IS NULL OR t.completed_day >= days.day)
         AND (t.deleted_day IS NULL OR t.deleted_day > days.day)
        GROUP BY days.day
        ORDER BY days.day
    )"_s, {from.toJulianDay(), to.toJulianDay()})) {
        return {};
    }
    QVariantList rows;
    while (query.next()) {
        rows.append(QVariantMap{{u"day"_s, QDate::fromJulianDay(query.value(0).toLongLong()).toString(Qt::ISODate)},
                                {u"total"_s, query.value(1).toInt()},
                                {u"done"_s, query.value(2).toInt()}});
    }
    if (query.lastError().isValid()) {
        fail(u"No se pudo leer el historial: "_s + query.lastError().text());
        return {};
    }
    return rows;
}

bool TaskStore::writeTask(std::optional<qint64> id, const std::function<bool(QSqlQuery &, qint64)> &operation)
{
    if (!ensureOpen()) {
        return false;
    }
    const bool saved = transaction([&](QSqlQuery &query) {
        const qint64 day = m_today().toJulianDay();
        if (id) {
            if (!execute(query, u"SELECT 1 FROM tasks WHERE id = ? AND created_day <= ? AND deleted_day IS NULL"
                                " AND (completed_day IS NULL OR completed_day = ?)"_s, {*id, day, day})) {
                return false;
            }
            if (!query.next()) {
                return fail(u"La tarea ya no está en la lista de hoy."_s);
            }
            query.finish();
        }
        return operation(query, day);
    });
    if (saved) {
        Q_EMIT changed();
    }
    return saved;
}

bool TaskStore::addTask(const QString &title)
{
    const QString text = singleLine(title);
    if (text.isEmpty()) {
        return fail(u"Escribe un nombre para la tarea."_s);
    }
    return writeTask(std::nullopt, [&](QSqlQuery &query, qint64 day) {
        const qint64 now = nowMs();
        if (!execute(query, u"INSERT INTO tasks(created_day, uuid, status_at) VALUES (?, ?, ?)"_s,
                     {day, QUuid::createUuid().toString(QUuid::WithoutBraces), now})) {
            return false;
        }
        const QVariant id = query.lastInsertId();
        return execute(query, u"INSERT INTO task_titles(task_id, from_day, title, updated_at) VALUES (?, ?, ?, ?)"_s,
                       {id, day, text, now});
    });
}

bool TaskStore::renameTask(qint64 id, const QString &title)
{
    const QString text = singleLine(title);
    if (text.isEmpty()) {
        return fail(u"El nombre de la tarea no puede quedar vacío."_s);
    }
    return writeTask(id, [&](QSqlQuery &query, qint64 day) {
        return execute(query, u"INSERT INTO task_titles(task_id, from_day, title, updated_at) VALUES (?, ?, ?, ?)"
                              " ON CONFLICT(task_id, from_day) DO UPDATE SET title = excluded.title,"
                              " updated_at = excluded.updated_at, dirty = dirty + 1"_s, {id, day, text, nowMs()});
    });
}

bool TaskStore::setDone(qint64 id, bool done)
{
    return writeTask(id, [&](QSqlQuery &query, qint64 day) {
        return execute(query, u"UPDATE tasks SET completed_day = ?, status_at = ?, dirty = dirty + 1 WHERE id = ?"_s,
                       {done ? QVariant(day) : QVariant(), nowMs(), id});
    });
}

bool TaskStore::deleteTask(qint64 id)
{
    return writeTask(id, [&](QSqlQuery &query, qint64 day) {
        return execute(query, u"UPDATE tasks SET deleted_day = ?, dirty = dirty + 1 WHERE id = ?"_s, {day, id});
    });
}

bool TaskStore::exportMarkdown(const QString &isoDate, const QUrl &destination)
{
    const QString path = destination.toLocalFile();
    if (path.isEmpty() || !path.endsWith(u".md"_s, Qt::CaseInsensitive)) {
        return fail(u"Elige un archivo local con la extensión .md."_s);
    }
    const QDate date = QDate::fromString(isoDate, Qt::ISODate);
    QVariantList tasks;
    if (!readDay(date, tasks)) {
        return false;
    }
    QString text = u"# Tareas — "_s + date.toString(Qt::ISODate) + u'\n';
    if (!tasks.isEmpty()) {
        text += u'\n';
    }
    for (const auto &task : tasks) {
        const auto row = task.toMap();
        text += row.value(u"done"_s).toBool() ? u"- [x] "_s : u"- [ ] "_s;
        text += markdownTitle(row.value(u"title"_s).toString()) + u'\n';
    }
    QSaveFile file(path);
    const QByteArray bytes = text.toUtf8();
    if (!file.open(QIODevice::WriteOnly) || file.write(bytes) != bytes.size() || !file.commit()) {
        return fail(u"No se pudo exportar el archivo: "_s + file.errorString());
    }
    return true;
}

QJsonObject TaskStore::pendingChanges()
{
    if (!ensureOpen()) {
        return {};
    }
    QSqlQuery query(m_db);
    QJsonArray tasks;
    QJsonArray titles;
    if (!execute(query, u"SELECT uuid, created_day, completed_day, deleted_day, status_at, dirty FROM tasks"
                        " WHERE dirty > 0 ORDER BY id"_s)) {
        return {};
    }
    while (query.next()) {
        tasks.append(QJsonObject{{u"id"_s, query.value(0).toString()},
                                 {u"created_day"_s, isoDay(query.value(1))},
                                 {u"completed_day"_s, isoDay(query.value(2))},
                                 {u"deleted_day"_s, isoDay(query.value(3))},
                                 {u"status_at"_s, query.value(4).toLongLong()},
                                 {u"dirty"_s, query.value(5).toLongLong()}});
    }
    if (!execute(query, u"SELECT t.uuid, n.from_day, n.title, n.updated_at, n.dirty FROM task_titles AS n"
                        " JOIN tasks AS t ON t.id = n.task_id WHERE n.dirty > 0 ORDER BY n.task_id, n.from_day"_s)) {
        return {};
    }
    while (query.next()) {
        titles.append(QJsonObject{{u"task_id"_s, query.value(0).toString()},
                                  {u"from_day"_s, isoDay(query.value(1))},
                                  {u"title"_s, query.value(2).toString()},
                                  {u"updated_at"_s, query.value(3).toLongLong()},
                                  {u"dirty"_s, query.value(4).toLongLong()}});
    }
    return {{u"tasks"_s, tasks}, {u"titles"_s, titles}};
}

bool TaskStore::hasPendingChanges()
{
    if (!ensureOpen()) {
        return false;
    }
    QSqlQuery query(m_db);
    return execute(query, u"SELECT EXISTS (SELECT 1 FROM tasks WHERE dirty > 0)"
                          " OR EXISTS (SELECT 1 FROM task_titles WHERE dirty > 0)"_s)
        && query.next() && query.value(0).toBool();
}

bool TaskStore::markSynced(const QJsonObject &sent)
{
    if (!ensureOpen()) {
        return false;
    }
    // A row edited again while the request was in flight keeps a higher counter and stays pending.
    return transaction([&](QSqlQuery &query) {
        for (const auto &value : sent.value(u"tasks"_s).toArray()) {
            const auto task = value.toObject();
            if (!execute(query, u"UPDATE tasks SET dirty = 0 WHERE uuid = ? AND dirty = ?"_s,
                         {task.value(u"id"_s).toString(), task.value(u"dirty"_s).toInteger()})) {
                return false;
            }
        }
        for (const auto &value : sent.value(u"titles"_s).toArray()) {
            const auto title = value.toObject();
            const auto day = julianDay(title.value(u"from_day"_s));
            if (day && !execute(query, u"UPDATE task_titles SET dirty = 0 WHERE task_id = (SELECT id FROM tasks WHERE uuid = ?)"
                                       " AND from_day = ? AND dirty = ?"_s,
                                {title.value(u"task_id"_s).toString(), *day, title.value(u"dirty"_s).toInteger()})) {
                return false;
            }
        }
        return true;
    });
}

bool TaskStore::applyRemote(const QJsonArray &tasks, const QJsonArray &titles)
{
    if (!ensureOpen()) {
        return false;
    }
    int applied = 0;
    const bool saved = transaction([&](QSqlQuery &query) {
        for (const auto &value : tasks) {
            const auto task = value.toObject();
            const QString uuid = task.value(u"id"_s).toString();
            const auto created = julianDay(task.value(u"created_day"_s));
            if (uuid.isEmpty() || !created) {
                continue;
            }
            const auto completed = julianDay(task.value(u"completed_day"_s));
            const auto deleted = julianDay(task.value(u"deleted_day"_s));
            const qint64 statusAt = task.value(u"status_at"_s).toInteger();
            if (!execute(query, u"SELECT id, created_day, completed_day, deleted_day, status_at FROM tasks WHERE uuid = ?"_s, {uuid})) {
                return false;
            }
            if (!query.next()) {
                query.finish();
                if (!execute(query, u"INSERT INTO tasks(uuid, created_day, completed_day, deleted_day, status_at, dirty)"
                                    " VALUES (?, ?, ?, ?, ?, 0)"_s,
                             {uuid, *created, nullable(completed), nullable(deleted), statusAt})) {
                    return false;
                }
                ++applied;
                continue;
            }
            const qint64 id = query.value(0).toLongLong();
            const qint64 localCreated = query.value(1).toLongLong();
            const auto localCompleted = optionalDay(query.value(2));
            const auto localDeleted = optionalDay(query.value(3));
            const qint64 localStatusAt = query.value(4).toLongLong();
            query.finish();
            const qint64 mergedCreated = std::min(localCreated, *created);
            const auto mergedDeleted = earliest(localDeleted, deleted);
            const bool remoteStatus = statusAt > localStatusAt;
            const auto mergedCompleted = remoteStatus ? completed : localCompleted;
            if (mergedCreated == localCreated && mergedDeleted == localDeleted && mergedCompleted == localCompleted
                && !remoteStatus) {
                continue;
            }
            if (!execute(query, u"UPDATE tasks SET created_day = ?, completed_day = ?, deleted_day = ?, status_at = ? WHERE id = ?"_s,
                         {mergedCreated, nullable(mergedCompleted), nullable(mergedDeleted), std::max(localStatusAt, statusAt), id})) {
                return false;
            }
            ++applied;
        }
        for (const auto &value : titles) {
            const auto row = value.toObject();
            const auto day = julianDay(row.value(u"from_day"_s));
            const QString text = singleLine(row.value(u"title"_s).toString());
            const qint64 updatedAt = row.value(u"updated_at"_s).toInteger();
            if (!day || text.isEmpty()) {
                continue;
            }
            if (!execute(query, u"SELECT id FROM tasks WHERE uuid = ?"_s, {row.value(u"task_id"_s).toString()})) {
                return false;
            }
            if (!query.next()) {
                continue;
            }
            const qint64 taskId = query.value(0).toLongLong();
            query.finish();
            if (!execute(query, u"SELECT title, updated_at FROM task_titles WHERE task_id = ? AND from_day = ?"_s, {taskId, *day})) {
                return false;
            }
            if (!query.next()) {
                query.finish();
                if (!execute(query, u"INSERT INTO task_titles(task_id, from_day, title, updated_at, dirty) VALUES (?, ?, ?, ?, 0)"_s,
                             {taskId, *day, text, updatedAt})) {
                    return false;
                }
                ++applied;
                continue;
            }
            const bool newer = updatedAt > query.value(1).toLongLong();
            const bool differs = query.value(0).toString() != text;
            query.finish();
            if (newer && !execute(query, u"UPDATE task_titles SET title = ?, updated_at = ? WHERE task_id = ? AND from_day = ?"_s,
                                  {text, updatedAt, taskId, *day})) {
                return false;
            }
            applied += newer && differs;
        }
        return true;
    });
    if (saved && applied > 0) {
        Q_EMIT changed();
    }
    return saved;
}

QVariant TaskStore::syncValue(const QString &key)
{
    if (!ensureOpen()) {
        return {};
    }
    QSqlQuery query(m_db);
    if (!execute(query, u"SELECT value FROM sync_state WHERE key = ?"_s, {key}) || !query.next()) {
        return {};
    }
    return query.value(0);
}

bool TaskStore::setSyncValue(QSqlQuery &query, const QString &key, const QVariant &value)
{
    return execute(query, u"INSERT INTO sync_state(key, value) VALUES (?, ?)"
                          " ON CONFLICT(key) DO UPDATE SET value = excluded.value"_s, {key, value});
}

qint64 TaskStore::syncCursor()
{
    return syncValue(u"cursor"_s).toLongLong();
}

bool TaskStore::setSyncCursor(qint64 cursor)
{
    if (!ensureOpen()) {
        return false;
    }
    if (syncCursor() == cursor) {
        return true;
    }
    return transaction([&](QSqlQuery &query) {
        return setSyncValue(query, u"cursor"_s, cursor);
    });
}

bool TaskStore::useSyncAccount(const QString &account)
{
    if (!ensureOpen()) {
        return false;
    }
    if (syncValue(u"account"_s).toString() == account) {
        return true;
    }
    return transaction([&](QSqlQuery &query) {
        return setSyncValue(query, u"account"_s, account)
            && setSyncValue(query, u"cursor"_s, 0)
            && execute(query, u"UPDATE tasks SET dirty = dirty + 1"_s)
            && execute(query, u"UPDATE task_titles SET dirty = dirty + 1"_s);
    });
}
