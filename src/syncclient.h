#pragma once

#include <QDateTime>
#include <QFileSystemWatcher>
#include <QJsonObject>
#include <QNetworkAccessManager>
#include <QObject>
#include <QPointer>
#include <QTimer>
#include <QtQml/qqmlregistration.h>

#include <functional>

#include "taskstore.h"

class QNetworkReply;

// Keeps a TaskStore in step with the shared copy in Supabase (see supabase/).
// The session is kept in a file next to the history, shared by every widget.
class SyncClient : public QObject
{
    Q_OBJECT
    QML_ELEMENT
    Q_PROPERTY(TaskStore *store READ store WRITE setStore NOTIFY storeChanged)
    Q_PROPERTY(QString serverUrl READ serverUrl NOTIFY accountChanged)
    Q_PROPERTY(QString apiKey READ apiKey NOTIFY accountChanged)
    Q_PROPERTY(QString email READ email NOTIFY accountChanged)
    Q_PROPERTY(bool signedIn READ signedIn NOTIFY accountChanged)
    Q_PROPERTY(State state READ state NOTIFY stateChanged)
    Q_PROPERTY(QString message READ message NOTIFY stateChanged)
    Q_PROPERTY(QDateTime lastSync READ lastSync NOTIFY stateChanged)

public:
    enum State { SignedOut, Idle, Working, Failed };
    Q_ENUM(State)

    explicit SyncClient(QObject *parent = nullptr);
    explicit SyncClient(const QString &sessionPath, QObject *parent = nullptr);

    TaskStore *store() const;
    void setStore(TaskStore *store);
    QString serverUrl() const;
    QString apiKey() const;
    QString email() const;
    bool signedIn() const;
    State state() const;
    QString message() const;
    QDateTime lastSync() const;

    Q_INVOKABLE void signIn(const QString &serverUrl, const QString &apiKey, const QString &email, const QString &password);
    Q_INVOKABLE void signUp(const QString &serverUrl, const QString &apiKey, const QString &email, const QString &password);
    Q_INVOKABLE void signOut();
    Q_INVOKABLE void syncNow();

Q_SIGNALS:
    void storeChanged();
    void accountChanged();
    void stateChanged();
    void notice(const QString &text, bool isError);

private:
    using Reply = std::function<void(int status, const QJsonObject &body)>;

    void loadSession();
    void saveSession();
    void setState(State state, const QString &message = {});
    void post(const QString &path, const QJsonObject &body, bool authorized, const Reply &done);
    void authenticate(const QString &grant, const QJsonObject &body, const std::function<void(bool)> &done);
    void withToken(const std::function<void()> &next);
    void push();
    void pull();
    void finish();
    void fail(const QString &message);
    bool adoptSession(const QJsonObject &body);
    QString describe(int status, const QJsonObject &body) const;

    QString m_sessionPath;
    QPointer<TaskStore> m_store;
    QNetworkAccessManager m_network;
    QFileSystemWatcher m_watcher;
    QTimer m_periodic;
    QTimer m_debounce;
    QString m_url;
    QString m_key;
    QString m_email;
    QString m_user;
    QString m_refreshToken;
    QString m_accessToken;
    QDateTime m_accessExpiry;
    State m_state = SignedOut;
    QString m_message;
    QDateTime m_lastSync;
    QJsonObject m_sent;
    bool m_running = false;
    bool m_again = false;
    int m_failures = 0;
};
