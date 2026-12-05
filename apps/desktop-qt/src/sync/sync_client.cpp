#include "sync_client.h"

#include "protocol.h"

#include <QJsonDocument>
#include <QNetworkReply>

#include <memory>

namespace cm::sync {
namespace {

const QString kCursorKey = QStringLiteral("sync_cursor");
constexpr int kIntervalMs = 5 * 60 * 1000;
constexpr int kSyncTimeoutMs = 30'000;
constexpr int kLoginTimeoutMs = 15'000;

QNetworkRequest jsonRequest(const QString &url, int timeoutMs) {
    QNetworkRequest request{QUrl(url)};
    request.setHeader(QNetworkRequest::ContentTypeHeader, "application/json");
    request.setTransferTimeout(timeoutMs);
    return request;
}

QByteArray toBody(const QJsonObject &json) {
    return QJsonDocument(json).toJson(QJsonDocument::Compact);
}

QString describe(QNetworkReply *reply) {
    const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
    switch (status) {
    case 0:
        return "Нет связи с сервером: " + reply->errorString();
    case 401:
        return "Неверный логин, пароль или токен";
    case 403:
        return "Регистрация на сервере отключена";
    case 409:
        return "Такой пользователь уже существует";
    case 429: {
        bool ok = false;
        const qint64 secs = reply->rawHeader("retry-after").toLongLong(&ok);
        if (ok)
            return QString("Слишком много неудачных попыток входа, подождите %1 мин.")
                .arg((secs + 59) / 60);
        return "Слишком много неудачных попыток входа, попробуйте позже";
    }
    default:
        return QString("Сервер ответил кодом %1").arg(status);
    }
}

} // namespace

Client::Client(Db &db, QString serverUrl, Token token)
    : db_(db), baseUrl_(baseUrl(serverUrl)), token_(std::move(token)) {
    periodic_.setInterval(kIntervalMs);
    connect(&periodic_, &QTimer::timeout, this, [this] { sync(); });
}

void Client::startPeriodic() {
    periodic_.start();
    sync();
}

void Client::sync(Done done) {
    if (done)
        queue_.append(std::move(done));
    requested_ = true;
    if (!running_)
        startRound();
}

void Client::refresh(int budgetMs, std::function<void()> then) {
    auto pending = std::make_shared<std::function<void()>>(std::move(then));
    const auto once = [pending] {
        if (auto call = std::exchange(*pending, nullptr))
            call();
    };
    QTimer::singleShot(budgetMs, this, once);
    sync([once](const QString &error) {
        if (!error.isEmpty())
            qWarning("sync before show failed: %s", qUtf8Printable(error));
        once();
    });
}

void Client::startRound() {
    requested_ = false;
    const QList<Done> waiting = std::exchange(queue_, {});
    const QString token = token_();
    if (baseUrl_.isEmpty() || token.isEmpty()) {
        finishRound(waiting, {});
        return;
    }
    running_ = true;

    const Changes dirty{db_.dirtyDays(), db_.dirtySteps(), db_.dirtyHealth()};
    const qint64 cursor = db_.meta(kCursorKey).value_or("0").toLongLong();
    QNetworkRequest request = jsonRequest(baseUrl_ + "/api/sync", kSyncTimeoutMs);
    request.setRawHeader("Authorization", "Bearer " + token.toUtf8());
    QNetworkReply *reply = network_.post(request, toBody(sync::request(cursor, dirty)));

    connect(reply, &QNetworkReply::finished, this, [this, reply, token, dirty, waiting] {
        reply->deleteLater();
        if (token != token_()) {
            // Logged out or switched accounts meanwhile: the answer belongs to nobody.
            finishRound(waiting, {});
            return;
        }
        if (reply->error() != QNetworkReply::NoError) {
            finishRound(waiting, describe(reply));
            return;
        }
        const auto response = parseResponse(reply->readAll());
        if (!response) {
            finishRound(waiting, "Непонятный ответ сервера");
            return;
        }
        for (const DayRecord &d : dirty.days)
            db_.markClean(d.date, d.updatedAt);
        for (const StepsRecord &s : dirty.steps)
            db_.markStepsClean(s.date, s.updatedAt);
        for (const HealthRecord &h : dirty.health)
            db_.markHealthClean(h.date, h.updatedAt);
        for (const DayRecord &d : response->changes.days)
            db_.applyRemoteDay(d);
        for (const HealthRecord &h : response->changes.health)
            db_.applyRemoteHealth(h);
        for (const StepsRecord &s : response->changes.steps)
            db_.applyRemoteSteps(s);
        db_.setMeta(kCursorKey, QString::number(response->cursor));
        if (!response->changes.isEmpty() && pulled)
            pulled();
        finishRound(waiting, {});
    });
}

void Client::finishRound(const QList<Done> &waiting, const QString &error) {
    running_ = false;
    if (!error.isEmpty() && waiting.isEmpty())
        qWarning("sync failed: %s", qUtf8Printable(error));
    for (const Done &done : waiting)
        done(error);
    // Something asked for a sync while this round was in flight.
    if (requested_ && !running_)
        startRound();
}

void Client::authenticate(const QString &username, const QString &password, bool registerAccount,
                          LoggedIn done) {
    const QString name = username.trimmed();
    if (name.isEmpty() || password.isEmpty()) {
        done({}, "Заполните логин и пароль");
        return;
    }
    const QString path = registerAccount ? "/api/register" : "/api/login";
    QNetworkReply *reply = network_.post(jsonRequest(baseUrl_ + path, kLoginTimeoutMs),
                                         toBody({{"username", name}, {"password", password}}));
    connect(reply, &QNetworkReply::finished, this, [reply, done] {
        reply->deleteLater();
        if (reply->error() != QNetworkReply::NoError) {
            done({}, describe(reply));
            return;
        }
        const QString token = QJsonDocument::fromJson(reply->readAll())["token"].toString();
        done(token, token.isEmpty() ? QString("Непонятный ответ сервера") : QString());
    });
}

void Client::resetCursor() {
    db_.setMeta(kCursorKey, "0");
}

} // namespace cm::sync
