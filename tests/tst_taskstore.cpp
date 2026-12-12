#include "taskstore.h"

#include <QDateTime>
#include <QFile>
#include <QJsonArray>
#include <QJsonObject>
#include <QSignalSpy>
#include <QSqlQuery>
#include <QTemporaryDir>
#include <QTest>

using namespace Qt::StringLiterals;

class TaskStoreTest : public QObject
{
    Q_OBJECT

private Q_SLOTS:
    void rollsOverWithoutRewritingYesterday();
    void keepsTitleAndDeletionHistory();
    void carriesOverWhileOfflineWithoutNewRows();
    void exportsTheSelectedDay();
    void protectsDataOnFailureAndStaleActions();
    void summarizesDays();
    void migratesVersionOneKeepingHistory();
    void tracksPendingChangesUntilSynced();
    void mergesRemoteChanges();
};

void TaskStoreTest::rollsOverWithoutRewritingYesterday()
{
    QTemporaryDir dir;
    QDate now(2026, 11, 29);
    TaskStore store(dir.filePath(u"historial.sqlite3"_s), [&] { return now; });
    const auto sunday = now.toString(Qt::ISODate);
    QVERIFY(store.addTask(u"A"_s));
    QVERIFY(store.addTask(u"B"_s));
    const auto original = store.tasksForDay(sunday);
    QCOMPARE(original.size(), 2);
    auto first = original.at(0).toMap();
    auto second = original.at(1).toMap();
    QVERIFY(store.setDone(first[u"taskId"_s].toLongLong(), true));
    now = now.addDays(1);
    const auto monday = now.toString(Qt::ISODate);
    QCOMPARE(store.tasksForDay(monday), QVariantList{second});
    QVERIFY(store.setDone(second[u"taskId"_s].toLongLong(), true));
    QVERIFY(store.setDone(second[u"taskId"_s].toLongLong(), false));
    QCOMPARE(store.tasksForDay(monday), QVariantList{second});
    QVERIFY(store.setDone(second[u"taskId"_s].toLongLong(), true));
    first[u"done"_s] = true;
    QCOMPARE(store.tasksForDay(sunday), (QVariantList{first, second}));
    second[u"done"_s] = true;
    QCOMPARE(store.tasksForDay(monday), QVariantList{second});
    now = now.addDays(1);
    QVERIFY(store.tasksForDay(now.toString(Qt::ISODate)).isEmpty());
}

void TaskStoreTest::keepsTitleAndDeletionHistory()
{
    QTemporaryDir dir;
    QDate now(2026, 11, 29);
    TaskStore store(dir.filePath(u"historial.sqlite3"_s), [&] { return now; });
    QVERIFY(!store.addTask(u"   "_s));
    QVERIFY(store.addTask(u"  Revisar\nel capítulo  "_s));
    const auto initial = store.tasksForDay(u"2026-11-29"_s);
    QCOMPARE(initial.size(), 1);
    const auto task = initial.first().toMap();
    QCOMPARE(task.value(u"title"_s).toString(), u"Revisar el capítulo"_s);
    const auto id = task.value(u"taskId"_s).toLongLong();
    now = now.addDays(1);
    QVERIFY(store.renameTask(id, u"Borrador"_s));
    QVERIFY(store.renameTask(id, u"Capítulo final"_s));
    QVERIFY(!store.renameTask(id, u"\n"_s));
    QCOMPARE(store.tasksForDay(u"2026-11-30"_s).first().toMap().value(u"title"_s).toString(), u"Capítulo final"_s);
    now = now.addDays(1);
    QVERIFY(store.deleteTask(id));
    QVERIFY(store.tasksForDay(u"2026-12-01"_s).isEmpty());
    QCOMPARE(store.tasksForDay(u"2026-11-29"_s), initial);
    QCOMPARE(store.tasksForDay(u"2026-11-30"_s).first().toMap().value(u"title"_s).toString(), u"Capítulo final"_s);
}

void TaskStoreTest::carriesOverWhileOfflineWithoutNewRows()
{
    QTemporaryDir dir;
    QDate now(2026, 10, 24);
    const QString path = dir.filePath(u"historial.sqlite3"_s);
    {
        TaskStore store(path, [&] { return now; });
        QVERIFY(store.addTask(u"Una sola vez"_s));
    }
    now = now.addDays(30);
    TaskStore reopened(path, [&] { return now; });
    for (int back = 0; back <= 30; ++back) {
        QCOMPARE(reopened.tasksForDay(now.addDays(-back).toString(Qt::ISODate)).size(), 1);
    }
    const QString name = u"row-count"_s;
    {
        auto db = QSqlDatabase::addDatabase(u"QSQLITE"_s, name);
        db.setDatabaseName(path);
        QVERIFY(db.open());
        QSqlQuery query(db);
        QVERIFY(query.exec(u"SELECT (SELECT COUNT(*) FROM tasks), (SELECT COUNT(*) FROM task_titles)"_s));
        QVERIFY(query.next());
        QCOMPARE(query.value(0).toInt(), 1);
        QCOMPARE(query.value(1).toInt(), 1);
    }
    QSqlDatabase::removeDatabase(name);
}

void TaskStoreTest::exportsTheSelectedDay()
{
    QTemporaryDir dir;
    QDate now(2026, 11, 29);
    TaskStore store(dir.filePath(u"historial.sqlite3"_s), [&] { return now; });
    QVERIFY(store.addTask(u"Notas [á] 📝"_s));
    QVERIFY(store.addTask(u"Leer"_s));
    auto rows = store.tasksForDay(u"2026-11-29"_s);
    QCOMPARE(rows.size(), 2);
    QVERIFY(store.setDone(rows.at(1).toMap().value(u"taskId"_s).toLongLong(), true));
    now = now.addDays(1);
    QVERIFY(store.setDone(rows.at(0).toMap().value(u"taskId"_s).toLongLong(), true));
    QFile file(dir.filePath(u"Día anterior.md"_s));
    QVERIFY(store.exportMarkdown(u"2026-11-29"_s, QUrl::fromLocalFile(file.fileName())));
    QVERIFY(file.open(QIODevice::ReadOnly));
    const auto expected = u"# Tareas — 2026-11-29\n\n- [ ] Notas \\[á\\] 📝\n- [x] Leer\n"_s.toUtf8();
    QCOMPARE(file.readAll(), expected);
    file.close();
    QVERIFY(!store.exportMarkdown(u"fecha inválida"_s, QUrl::fromLocalFile(file.fileName())));
    QVERIFY(file.open(QIODevice::ReadOnly));
    QCOMPARE(file.readAll(), expected);
}

void TaskStoreTest::protectsDataOnFailureAndStaleActions()
{
    QTemporaryDir dir;
    QDate now(2026, 11, 29);
    const QString path = dir.filePath(u"historial.sqlite3"_s);
    TaskStore first(path, [&] { return now; });
    TaskStore second(path, [&] { return now; });
    QSignalSpy errors(&second, &TaskStore::errorOccurred);
    QVERIFY(first.addTask(u"Compartida"_s));
    const auto rows = second.tasksForDay(now.toString(Qt::ISODate));
    QCOMPARE(rows.size(), 1);
    const auto id = rows.first().toMap().value(u"taskId"_s).toLongLong();
    QVERIFY(first.setDone(id, true));
    now = now.addDays(1);
    QVERIFY(!second.setDone(id, false));
    QVERIFY(!second.renameTask(id, u"Tarde"_s));
    QVERIFY(!second.exportMarkdown(now.toString(Qt::ISODate), QUrl::fromLocalFile(dir.filePath(u"no-existe/archivo.md"_s))));
    QCOMPARE(errors.count(), 3);
    QCOMPARE(first.tasksForDay(u"2026-11-29"_s).first().toMap().value(u"title"_s).toString(), u"Compartida"_s);
}

void TaskStoreTest::summarizesDays()
{
    QTemporaryDir dir;
    QDate now(2026, 11, 29);
    TaskStore store(dir.filePath(u"historial.sqlite3"_s), [&] { return now; });
    QSignalSpy errors(&store, &TaskStore::errorOccurred);
    const auto summary = [](const QString &day, int total, int done) {
        return QVariant(QVariantMap{{u"day"_s, day}, {u"total"_s, total}, {u"done"_s, done}});
    };
    QVERIFY(store.addTask(u"Hecha"_s));
    QVERIFY(store.addTask(u"Arrastrada"_s));
    QVERIFY(store.addTask(u"Borrada"_s));
    const auto rows = store.tasksForDay(now.toString(Qt::ISODate));
    QVERIFY(store.setDone(rows.at(0).toMap().value(u"taskId"_s).toLongLong(), true));
    now = now.addDays(1);
    QVERIFY(store.deleteTask(rows.at(2).toMap().value(u"taskId"_s).toLongLong()));
    now = now.addDays(1);
    QVERIFY(store.setDone(rows.at(1).toMap().value(u"taskId"_s).toLongLong(), true));

    // Future days are dropped; days before the first task count zero.
    QCOMPARE(store.daySummaries(u"2026-11-28"_s, u"2026-12-05"_s),
             (QVariantList{summary(u"2026-11-28"_s, 0, 0), summary(u"2026-11-29"_s, 3, 1),
                           summary(u"2026-11-30"_s, 1, 0), summary(u"2026-12-01"_s, 1, 1)}));
    QVERIFY(store.daySummaries(u"2026-12-02"_s, u"2026-12-05"_s).isEmpty());
    QCOMPARE(errors.count(), 0);
    QVERIFY(store.daySummaries(u"2026-12-01"_s, u"2026-11-29"_s).isEmpty());
    QVERIFY(store.daySummaries(u"ayer"_s, u"2026-11-29"_s).isEmpty());
    QCOMPARE(errors.count(), 2);
}

void TaskStoreTest::migratesVersionOneKeepingHistory()
{
    QTemporaryDir dir;
    const QString path = dir.filePath(u"historial.sqlite3"_s);
    const QString name = u"version-one"_s;
    {
        auto db = QSqlDatabase::addDatabase(u"QSQLITE"_s, name);
        db.setDatabaseName(path);
        QVERIFY(db.open());
        QSqlQuery query(db);
        QVERIFY(query.exec(u"CREATE TABLE tasks (id INTEGER PRIMARY KEY, created_day INTEGER NOT NULL,"
                           " completed_day INTEGER, deleted_day INTEGER)"_s));
        QVERIFY(query.exec(u"CREATE TABLE task_titles (task_id INTEGER NOT NULL REFERENCES tasks(id),"
                           " from_day INTEGER NOT NULL, title TEXT NOT NULL, PRIMARY KEY (task_id, from_day)) WITHOUT ROWID"_s));
        const qint64 day = QDate(2026, 11, 29).toJulianDay();
        QVERIFY(query.exec(u"INSERT INTO tasks VALUES (1, %1, %1, NULL), (2, %1, NULL, NULL)"_s.arg(day)));
        QVERIFY(query.exec(u"INSERT INTO task_titles VALUES (1, %1, 'Vieja'), (2, %1, 'Abierta')"_s.arg(day)));
        QVERIFY(query.exec(u"PRAGMA user_version = 1"_s));
    }
    QSqlDatabase::removeDatabase(name);

    QDate now(2026, 11, 30);
    TaskStore store(path, [&] { return now; });
    const auto old = store.tasksForDay(u"2026-11-29"_s);
    QCOMPARE(old.size(), 2);
    QCOMPARE(old.at(0).toMap().value(u"title"_s).toString(), u"Vieja"_s);
    QVERIFY(old.at(0).toMap().value(u"done"_s).toBool());
    QCOMPARE(store.tasksForDay(u"2026-11-30"_s).size(), 1);
    // The old history is uploaded on the first sync.
    const auto pending = store.pendingChanges();
    const auto tasks = pending.value(u"tasks"_s).toArray();
    QCOMPARE(tasks.size(), 2);
    QCOMPARE(pending.value(u"titles"_s).toArray().size(), 2);
    QVERIFY(tasks.at(0).toObject().value(u"id"_s).toString() != tasks.at(1).toObject().value(u"id"_s).toString());
    QCOMPARE(tasks.at(0).toObject().value(u"id"_s).toString().size(), 36);
    QCOMPARE(tasks.at(0).toObject().value(u"completed_day"_s).toString(), u"2026-11-29"_s);
    QVERIFY(tasks.at(1).toObject().value(u"completed_day"_s).isNull());
}

void TaskStoreTest::tracksPendingChangesUntilSynced()
{
    QTemporaryDir dir;
    QDate now(2026, 11, 29);
    TaskStore store(dir.filePath(u"historial.sqlite3"_s), [&] { return now; });
    QVERIFY(!store.hasPendingChanges());
    QVERIFY(store.addTask(u"Nueva"_s));
    QVERIFY(store.hasPendingChanges());
    const auto sent = store.pendingChanges();
    const auto id = store.tasksForDay(u"2026-11-29"_s).first().toMap().value(u"taskId"_s).toLongLong();
    // Completed while the request was in flight: the task stays pending, the title does not.
    QVERIFY(store.setDone(id, true));
    QVERIFY(store.markSynced(sent));
    const auto again = store.pendingChanges();
    QCOMPARE(again.value(u"tasks"_s).toArray().size(), 1);
    QCOMPARE(again.value(u"titles"_s).toArray().size(), 0);
    QCOMPARE(again.value(u"tasks"_s).toArray().first().toObject().value(u"completed_day"_s).toString(), u"2026-11-29"_s);
    QVERIFY(store.markSynced(again));
    QVERIFY(!store.hasPendingChanges());
    QCOMPARE(store.syncCursor(), 0);
    QVERIFY(store.setSyncCursor(42));
    QCOMPARE(store.syncCursor(), 42);
    // Another account starts from zero and receives everything.
    QVERIFY(store.useSyncAccount(u"otra"_s));
    QCOMPARE(store.syncCursor(), 0);
    QVERIFY(store.hasPendingChanges());
}

void TaskStoreTest::mergesRemoteChanges()
{
    QTemporaryDir dir;
    QDate now(2026, 12, 2);
    TaskStore store(dir.filePath(u"historial.sqlite3"_s), [&] { return now; });
    QSignalSpy changes(&store, &TaskStore::changed);
    const auto task = [](const QString &id, const QString &created, const QJsonValue &completed,
                         const QJsonValue &deleted, qint64 statusAt) {
        return QJsonObject{{u"id"_s, id}, {u"created_day"_s, created}, {u"completed_day"_s, completed},
                           {u"deleted_day"_s, deleted}, {u"status_at"_s, statusAt}};
    };
    const auto title = [](const QString &id, const QString &day, const QString &text, qint64 at) {
        return QJsonObject{{u"task_id"_s, id}, {u"from_day"_s, day}, {u"title"_s, text}, {u"updated_at"_s, at}};
    };
    const QString a = u"aaaaaaaa-0000-4000-8000-000000000001"_s;
    const QString b = u"aaaaaaaa-0000-4000-8000-000000000002"_s;
    QVERIFY(store.applyRemote({task(a, u"2026-12-01"_s, QJsonValue(), QJsonValue(), 10),
                               task(b, u"2026-12-01"_s, QJsonValue(), QJsonValue(), 10)},
                              {title(a, u"2026-12-01"_s, u"Del celular"_s, 10), title(b, u"2026-12-01"_s, u"Otra"_s, 10)}));
    QCOMPARE(changes.count(), 1);
    // Rows from the server are not sent back.
    QVERIFY(!store.hasPendingChanges());
    const auto today = store.tasksForDay(u"2026-12-02"_s);
    QCOMPARE(today.size(), 2);
    QCOMPARE(today.first().toMap().value(u"title"_s).toString(), u"Del celular"_s);

    // Completed today on the desktop (newest), deleted on the phone yesterday.
    const auto localA = today.at(0).toMap().value(u"taskId"_s).toLongLong();
    QVERIFY(store.setDone(localA, true));
    QVERIFY(store.applyRemote({task(a, u"2026-12-01"_s, QJsonValue(), QJsonValue(), 11),
                               task(b, u"2026-12-01"_s, QJsonValue(), u"2026-12-01"_s, 10)},
                              {title(a, u"2026-12-01"_s, u"Vieja"_s, 5), title(a, u"2026-12-02"_s, u"Renombrada"_s, 20)}));
    const auto merged = store.tasksForDay(u"2026-12-02"_s);
    QCOMPARE(merged.size(), 1);
    QVERIFY(merged.first().toMap().value(u"done"_s).toBool());
    QCOMPARE(merged.first().toMap().value(u"title"_s).toString(), u"Renombrada"_s);
    QCOMPARE(store.tasksForDay(u"2026-12-01"_s).first().toMap().value(u"title"_s).toString(), u"Del celular"_s);
    QVERIFY(store.tasksForDay(u"2026-12-01"_s).size() == 1);

    // A newer reopening from the phone wins; repeating it changes nothing.
    const qint64 later = QDateTime::currentMSecsSinceEpoch() + 60000;
    QVERIFY(store.applyRemote({task(a, u"2026-12-01"_s, QJsonValue(), QJsonValue(), later)}, {}));
    QVERIFY(!store.tasksForDay(u"2026-12-02"_s).first().toMap().value(u"done"_s).toBool());
    const int before = changes.count();
    QVERIFY(store.applyRemote({task(a, u"2026-12-01"_s, QJsonValue(), QJsonValue(), later)}, {}));
    QCOMPARE(changes.count(), before);
}

QTEST_GUILESS_MAIN(TaskStoreTest)
#include "tst_taskstore.moc"
