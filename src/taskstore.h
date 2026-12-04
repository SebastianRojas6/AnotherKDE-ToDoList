#pragma once

#include <QDate>
#include <QFileSystemWatcher>
#include <QObject>
#include <QSqlDatabase>
#include <QUrl>
#include <QVariantList>
#include <QtQml/qqmlregistration.h>

#include <functional>
#include <optional>

class QSqlQuery;

class TaskStore : public QObject
{
    Q_OBJECT
    QML_ELEMENT

public:
    explicit TaskStore(QObject *parent = nullptr);
    TaskStore(const QString &path, std::function<QDate()> today, QObject *parent = nullptr);
    ~TaskStore() override;

    Q_INVOKABLE QVariantList tasksForDay(const QString &isoDate);
    // One {day, total, done} map per day from fromIso to toIso, clamped to today.
    Q_INVOKABLE QVariantList daySummaries(const QString &fromIso, const QString &toIso);
    Q_INVOKABLE bool addTask(const QString &title);
    Q_INVOKABLE bool renameTask(qint64 id, const QString &title);
    Q_INVOKABLE bool setDone(qint64 id, bool done);
    Q_INVOKABLE bool deleteTask(qint64 id);
    Q_INVOKABLE bool exportMarkdown(const QString &isoDate, const QUrl &destination);

Q_SIGNALS:
    void changed();
    void errorOccurred(const QString &message);

private:
    bool ensureOpen();
    bool readDay(const QDate &date, QVariantList &rows);
    bool execute(QSqlQuery &query, const QString &statement, const QVariantList &values = {});
    bool transaction(const std::function<bool(QSqlQuery &)> &operation);
    bool writeTask(std::optional<qint64> id, const std::function<bool(QSqlQuery &, qint64)> &operation);
    bool fail(const QString &message);

    std::function<QDate()> m_today;
    QSqlDatabase m_db;
    QFileSystemWatcher m_watcher;
    bool m_ready = false;
};
