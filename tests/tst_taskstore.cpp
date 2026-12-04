#include "taskstore.h"

#include <QFile>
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

QTEST_GUILESS_MAIN(TaskStoreTest)
#include "tst_taskstore.moc"
