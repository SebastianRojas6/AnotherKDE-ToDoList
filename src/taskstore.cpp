#include "taskstore.h"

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
        if (version == 1) {
            return true;
        }
        if (version != 0) {
            return fail(u"Este historial pertenece a una versión más reciente de Hoy."_s);
        }
        return execute(query, u"CREATE TABLE tasks (id INTEGER PRIMARY KEY, created_day INTEGER NOT NULL,"
                               " completed_day INTEGER, deleted_day INTEGER)"_s)
            && execute(query, u"CREATE TABLE task_titles (task_id INTEGER NOT NULL REFERENCES tasks(id),"
                               " from_day INTEGER NOT NULL, title TEXT NOT NULL,"
                               " PRIMARY KEY (task_id, from_day)) WITHOUT ROWID"_s)
            && execute(query, u"PRAGMA user_version = 1"_s);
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
        if (!execute(query, u"INSERT INTO tasks(created_day) VALUES (?)"_s, {day})) {
            return false;
        }
        const QVariant id = query.lastInsertId();
        return execute(query, u"INSERT INTO task_titles(task_id, from_day, title) VALUES (?, ?, ?)"_s, {id, day, text});
    });
}

bool TaskStore::renameTask(qint64 id, const QString &title)
{
    const QString text = singleLine(title);
    if (text.isEmpty()) {
        return fail(u"El nombre de la tarea no puede quedar vacío."_s);
    }
    return writeTask(id, [&](QSqlQuery &query, qint64 day) {
        return execute(query, u"INSERT INTO task_titles(task_id, from_day, title) VALUES (?, ?, ?)"
                              " ON CONFLICT(task_id, from_day) DO UPDATE SET title = excluded.title"_s, {id, day, text});
    });
}

bool TaskStore::setDone(qint64 id, bool done)
{
    return writeTask(id, [&](QSqlQuery &query, qint64 day) {
        return execute(query, u"UPDATE tasks SET completed_day = ? WHERE id = ?"_s, {done ? QVariant(day) : QVariant(), id});
    });
}

bool TaskStore::deleteTask(qint64 id)
{
    return writeTask(id, [&](QSqlQuery &query, qint64 day) {
        return execute(query, u"UPDATE tasks SET deleted_day = ? WHERE id = ?"_s, {day, id});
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
