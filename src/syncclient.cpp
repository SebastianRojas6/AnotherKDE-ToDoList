#include "syncclient.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QSaveFile>
#include <QStandardPaths>
#include <QUrl>

#include <algorithm>

using namespace Qt::StringLiterals;

namespace
{
constexpr int periodMs = 60 * 1000;
constexpr int maxBackoffMs = 15 * 60 * 1000;

QString normalizedUrl(QString url)
{
    url = url.trimmed();
    while (url.endsWith(u'/')) {
        url.chop(1);
    }
    if (!url.isEmpty() && !url.contains(u"://"_s)) {
        url.prepend(u"https://"_s);
    }
    return url;
}
}

SyncClient::SyncClient(QObject *parent)
    : SyncClient(QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation) + u"/plasma-hoy/sync.json"_s, parent)
{
}

SyncClient::SyncClient(const QString &sessionPath, QObject *parent)
    : QObject(parent)
    , m_sessionPath(sessionPath)
{
    m_periodic.setInterval(periodMs);
    connect(&m_periodic, &QTimer::timeout, this, &SyncClient::syncNow);
    m_debounce.setSingleShot(true);
    m_debounce.setInterval(1500);
    connect(&m_debounce, &QTimer::timeout, this, &SyncClient::syncNow);
    // Another widget may sign in, sign out or rotate the refresh token.
    QDir().mkpath(QFileInfo(m_sessionPath).absolutePath());
    m_watcher.addPath(QFileInfo(m_sessionPath).absolutePath());
    connect(&m_watcher, &QFileSystemWatcher::directoryChanged, this, &SyncClient::loadSession);
    connect(&m_watcher, &QFileSystemWatcher::fileChanged, this, &SyncClient::loadSession);
    loadSession();
}

TaskStore *SyncClient::store() const
{
    return m_store;
}

void SyncClient::setStore(TaskStore *store)
{
    if (m_store == store) {
        return;
    }
    if (m_store) {
        disconnect(m_store, nullptr, this, nullptr);
    }
    m_store = store;
    if (m_store) {
        connect(m_store, &TaskStore::changed, this, [this] {
            if (signedIn() && !m_running && m_store->hasPendingChanges()) {
                m_debounce.start();
            }
        });
        if (signedIn()) {
            m_debounce.start();
        }
    }
    Q_EMIT storeChanged();
}

QString SyncClient::serverUrl() const
{
    return m_url;
}

QString SyncClient::apiKey() const
{
    return m_key;
}

QString SyncClient::email() const
{
    return m_email;
}

bool SyncClient::signedIn() const
{
    return !m_refreshToken.isEmpty();
}

SyncClient::State SyncClient::state() const
{
    return m_state;
}

QString SyncClient::message() const
{
    return m_message;
}

QDateTime SyncClient::lastSync() const
{
    return m_lastSync;
}

void SyncClient::loadSession()
{
    QFile file(m_sessionPath);
    QJsonObject session;
    if (file.open(QIODevice::ReadOnly)) {
        session = QJsonDocument::fromJson(file.readAll()).object();
        if (!m_watcher.files().contains(m_sessionPath)) {
            m_watcher.addPath(m_sessionPath);
        }
    }
    const QString url = session.value(u"url"_s).toString();
    const QString key = session.value(u"key"_s).toString();
    const QString email = session.value(u"email"_s).toString();
    const QString user = session.value(u"user"_s).toString();
    const QString refresh = session.value(u"refresh_token"_s).toString();
    if (url == m_url && key == m_key && email == m_email && user == m_user && refresh == m_refreshToken) {
        return;
    }
    m_url = url;
    m_key = key;
    m_email = email;
    m_user = user;
    if (refresh != m_refreshToken) {
        m_refreshToken = refresh;
        m_accessToken.clear();
    }
    Q_EMIT accountChanged();
    if (!m_running) {
        setState(signedIn() ? Idle : SignedOut);
    }
    if (signedIn()) {
        m_periodic.start();
        if (m_store && m_store->hasPendingChanges()) {
            m_debounce.start();
        }
    } else {
        m_periodic.stop();
    }
}

void SyncClient::saveSession()
{
    const QJsonObject session{{u"url"_s, m_url}, {u"key"_s, m_key}, {u"email"_s, m_email},
                              {u"user"_s, m_user}, {u"refresh_token"_s, m_refreshToken}};
    QSaveFile file(m_sessionPath);
    if (!file.open(QIODevice::WriteOnly)) {
        return;
    }
    file.setPermissions(QFileDevice::ReadOwner | QFileDevice::WriteOwner);
    file.write(QJsonDocument(session).toJson(QJsonDocument::Compact));
    file.commit();
}

void SyncClient::setState(State state, const QString &message)
{
    if (m_state == state && m_message == message) {
        return;
    }
    m_state = state;
    m_message = message;
    Q_EMIT stateChanged();
}

void SyncClient::post(const QString &path, const QJsonObject &body, bool authorized, const Reply &done)
{
    QNetworkRequest request(QUrl(m_url + path));
    request.setHeader(QNetworkRequest::ContentTypeHeader, u"application/json"_s);
    request.setRawHeader("apikey", m_key.toUtf8());
    if (authorized) {
        request.setRawHeader("Authorization", "Bearer " + m_accessToken.toUtf8());
    }
    request.setTransferTimeout(20000);
    QNetworkReply *reply = m_network.post(request, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [reply, done] {
        reply->deleteLater();
        const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QJsonDocument json = QJsonDocument::fromJson(reply->readAll());
        if (status == 0) {
            done(0, {{u"msg"_s, reply->errorString()}});
        } else {
            done(status, json.isObject() ? json.object() : QJsonObject{});
        }
    });
}

bool SyncClient::adoptSession(const QJsonObject &body)
{
    const QString access = body.value(u"access_token"_s).toString();
    const QString refresh = body.value(u"refresh_token"_s).toString();
    if (access.isEmpty() || refresh.isEmpty()) {
        return false;
    }
    m_accessToken = access;
    m_refreshToken = refresh;
    m_accessExpiry = QDateTime::currentDateTimeUtc().addSecs(body.value(u"expires_in"_s).toInt(3600));
    const auto user = body.value(u"user"_s).toObject();
    m_user = user.value(u"id"_s).toString(m_user);
    m_email = user.value(u"email"_s).toString(m_email);
    return true;
}

QString SyncClient::describe(int status, const QJsonObject &body) const
{
    const QString code = body.value(u"error_code"_s).toString(body.value(u"code"_s).toVariant().toString());
    if (status == 0) {
        return u"Sin conexión con el servidor."_s;
    }
    if (code == u"invalid_credentials"_s) {
        return u"Correo o contraseña incorrectos."_s;
    }
    if (code == u"email_not_confirmed"_s) {
        return u"Confirma tu correo antes de entrar."_s;
    }
    if (code == u"user_already_exists"_s || code == u"email_exists"_s) {
        return u"Ese correo ya tiene una cuenta. Entra con él."_s;
    }
    if (code == u"weak_password"_s) {
        return u"La contraseña es muy débil: usa al menos 6 caracteres."_s;
    }
    if (code == u"over_request_rate_limit"_s || code == u"over_email_send_rate_limit"_s || status == 429) {
        return u"Demasiados intentos. Espera un momento."_s;
    }
    if (status == 401 && body.value(u"message"_s).toString().contains(u"API key"_s, Qt::CaseInsensitive)) {
        return u"La clave pública no es válida para ese proyecto."_s;
    }
    if (code == u"PGRST202"_s) {
        return u"Falta preparar la base de datos (supabase/migrations)."_s;
    }
    const QString detail = body.value(u"msg"_s).toString(body.value(u"message"_s).toString(body.value(u"error_description"_s).toString()));
    return detail.isEmpty() ? u"El servidor respondió con el error %1."_s.arg(status) : detail;
}

void SyncClient::authenticate(const QString &grant, const QJsonObject &body, const std::function<void(bool)> &done)
{
    post(u"/auth/v1/token?grant_type="_s + grant, body, false, [this, grant, done](int status, const QJsonObject &reply) {
        if (status == 200 && adoptSession(reply)) {
            saveSession();
            done(true);
            return;
        }
        if (grant == u"refresh_token"_s && status >= 400 && status < 500) {
            // The refresh token was revoked or has expired: only signing in again helps.
            m_running = false;
            m_refreshToken.clear();
            m_accessToken.clear();
            saveSession();
            m_periodic.stop();
            Q_EMIT accountChanged();
            setState(SignedOut, u"La sesión expiró. Vuelve a entrar."_s);
            Q_EMIT notice(m_message, true);
        } else {
            fail(describe(status, reply));
        }
        done(false);
    });
}

void SyncClient::withToken(const std::function<void()> &next)
{
    if (!m_accessToken.isEmpty() && QDateTime::currentDateTimeUtc().secsTo(m_accessExpiry) > 60) {
        next();
        return;
    }
    authenticate(u"refresh_token"_s, {{u"refresh_token"_s, m_refreshToken}}, [next](bool ok) {
        if (ok) {
            next();
        }
    });
}

void SyncClient::signIn(const QString &serverUrl, const QString &apiKey, const QString &email, const QString &password)
{
    if (normalizedUrl(serverUrl).isEmpty() || apiKey.trimmed().isEmpty() || email.trimmed().isEmpty() || password.isEmpty()) {
        Q_EMIT notice(u"Completa la URL, la clave, el correo y la contraseña."_s, true);
        return;
    }
    m_url = normalizedUrl(serverUrl);
    m_key = apiKey.trimmed();
    m_email = email.trimmed();
    setState(Working, u"Entrando…"_s);
    authenticate(u"password"_s, {{u"email"_s, m_email}, {u"password"_s, password}}, [this](bool ok) {
        if (!ok) {
            setState(SignedOut, m_message);
            Q_EMIT notice(m_message, true);
            return;
        }
        if (m_store) {
            m_store->useSyncAccount(m_user);
        }
        Q_EMIT accountChanged();
        setState(Idle);
        Q_EMIT notice(u"Sesión iniciada. Sincronizando tus tareas."_s, false);
        m_periodic.start();
        syncNow();
    });
}

void SyncClient::signUp(const QString &serverUrl, const QString &apiKey, const QString &email, const QString &password)
{
    if (normalizedUrl(serverUrl).isEmpty() || apiKey.trimmed().isEmpty() || email.trimmed().isEmpty() || password.isEmpty()) {
        Q_EMIT notice(u"Completa la URL, la clave, el correo y la contraseña."_s, true);
        return;
    }
    m_url = normalizedUrl(serverUrl);
    m_key = apiKey.trimmed();
    m_email = email.trimmed();
    setState(Working, u"Creando la cuenta…"_s);
    post(u"/auth/v1/signup"_s, {{u"email"_s, m_email}, {u"password"_s, password}}, false,
         [this, email, password](int status, const QJsonObject &reply) {
        if (status != 200) {
            setState(SignedOut, describe(status, reply));
            Q_EMIT notice(m_message, true);
            return;
        }
        if (reply.contains(u"access_token"_s)) {
            // Email confirmation is off: the new account is already signed in.
            signIn(m_url, m_key, email, password);
            return;
        }
        saveSession();
        setState(SignedOut);
        Q_EMIT notice(u"Te enviamos un correo para confirmar la cuenta. Luego entra aquí."_s, false);
    });
}

void SyncClient::signOut()
{
    if (!m_accessToken.isEmpty()) {
        // Only this computer: a global logout would also sign out the phone.
        post(u"/auth/v1/logout?scope=local"_s, {}, true, [](int, const QJsonObject &) {});
    }
    m_refreshToken.clear();
    m_accessToken.clear();
    m_running = false;
    m_periodic.stop();
    m_debounce.stop();
    saveSession();
    Q_EMIT accountChanged();
    setState(SignedOut);
}

void SyncClient::syncNow()
{
    if (!signedIn() || !m_store) {
        return;
    }
    if (m_running) {
        m_again = true;
        return;
    }
    m_running = true;
    m_again = false;
    setState(Working, u"Sincronizando…"_s);
    withToken([this] { push(); });
}

void SyncClient::push()
{
    m_sent = m_store ? m_store->pendingChanges() : QJsonObject{};
    if (m_sent.value(u"tasks"_s).toArray().isEmpty() && m_sent.value(u"titles"_s).toArray().isEmpty()) {
        pull();
        return;
    }
    const QJsonObject body{{u"p_tasks"_s, m_sent.value(u"tasks"_s)}, {u"p_titles"_s, m_sent.value(u"titles"_s)}};
    post(u"/rest/v1/rpc/push_changes"_s, body, true, [this](int status, const QJsonObject &reply) {
        if (status < 200 || status >= 300) {
            if (status == 401) {
                m_accessToken.clear();
            }
            fail(describe(status, reply));
            return;
        }
        if (m_store) {
            m_store->markSynced(m_sent);
        }
        pull();
    });
}

void SyncClient::pull()
{
    if (!m_store) {
        finish();
        return;
    }
    post(u"/rest/v1/rpc/pull_changes"_s, {{u"p_since"_s, m_store->syncCursor()}}, true, [this](int status, const QJsonObject &reply) {
        if (status != 200) {
            if (status == 401) {
                m_accessToken.clear();
            }
            fail(describe(status, reply));
            return;
        }
        if (m_store && m_store->applyRemote(reply.value(u"tasks"_s).toArray(), reply.value(u"titles"_s).toArray())) {
            m_store->setSyncCursor(reply.value(u"cursor"_s).toInteger());
        }
        finish();
    });
}

void SyncClient::finish()
{
    m_running = false;
    m_failures = 0;
    m_lastSync = QDateTime::currentDateTime();
    m_periodic.start(periodMs);
    setState(Idle);
    Q_EMIT stateChanged();
    if (m_again || (m_store && m_store->hasPendingChanges())) {
        m_debounce.start();
    }
}

void SyncClient::fail(const QString &message)
{
    m_running = false;
    if (!signedIn()) {
        setState(SignedOut, message);
        return;
    }
    ++m_failures;
    // Retry sooner after the first failure, then back off up to 15 minutes.
    m_periodic.start(std::min(maxBackoffMs, periodMs / 2 << std::min(m_failures - 1, 5)));
    setState(Failed, message);
}
