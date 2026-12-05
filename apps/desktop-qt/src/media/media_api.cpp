#include "media_api.h"

#include "sync/http.h"
#include "sync/protocol.h"

#include <QDateTime>
#include <QJsonArray>
#include <QJsonDocument>
#include <QNetworkReply>

namespace cm::media {
namespace {

constexpr int kTimeoutMs = 30'000;
constexpr int kPageSize = 60;

// Minutes east of UTC, so the server knows where the user's day starts.
int tzOffsetMin() {
    return QDateTime::currentDateTime().offsetFromUtc() / 60;
}

} // namespace

Api::Api(QString serverUrl, Token token)
    : baseUrl_(sync::baseUrl(serverUrl)), token_(std::move(token)) {}

QString Api::absolute(const QString &url) const {
    return url.startsWith('/') ? baseUrl_ + url : url;
}

void Api::post(const QString &path, const QJsonObject &body,
               std::function<void(const QByteArray &, const QString &)> done) {
    const QString token = token_();
    if (baseUrl_.isEmpty() || token.isEmpty()) {
        done({}, "Войдите на сервер синхронизации");
        return;
    }
    QNetworkRequest request{QUrl(baseUrl_ + "/api/media/" + path)};
    request.setHeader(QNetworkRequest::ContentTypeHeader, "application/json");
    request.setRawHeader("Authorization", "Bearer " + token.toUtf8());
    request.setTransferTimeout(kTimeoutMs);
    QNetworkReply *reply =
        network_.post(request, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [reply, done] {
        reply->deleteLater();
        if (reply->error() != QNetworkReply::NoError)
            done({}, sync::describe(reply));
        else
            done(reply->readAll(), {});
    });
}

void Api::list(const QJsonValue &before, const QString &day, Reply<Page> reply) {
    const QJsonObject body{{"before", before},
                           {"day", day.isEmpty() ? QJsonValue() : QJsonValue(day)},
                           {"tz_offset_min", tzOffsetMin()},
                           {"limit", kPageSize}};
    post("list", body, [this, reply](const QByteArray &data, const QString &error) {
        if (!error.isEmpty()) {
            reply({}, error);
            return;
        }
        const QJsonObject json = QJsonDocument::fromJson(data).object();
        if (!json["items"].isArray()) {
            reply({}, "Непонятный ответ сервера");
            return;
        }
        Page page;
        page.nextBefore = json["next_before"].isObject() ? json["next_before"] : QJsonValue();
        for (const QJsonValue &v : json["items"].toArray()) {
            const QJsonObject i = v.toObject();
            page.items.append({i["id"].toString(), i["kind"].toString() == "video",
                               i["size"].toInteger(), i["taken_at"].toInteger(),
                               i["url"].toString(), absolute(i["thumb_url"].toString())});
        }
        reply(page, {});
    });
}

void Api::albums(const QString &before, Reply<Albums> reply) {
    const QJsonObject body{{"before", before.isEmpty() ? QJsonValue() : QJsonValue(before)},
                           {"tz_offset_min", tzOffsetMin()}};
    post("albums", body, [this, reply](const QByteArray &data, const QString &error) {
        if (!error.isEmpty()) {
            reply({}, error);
            return;
        }
        const QJsonObject json = QJsonDocument::fromJson(data).object();
        if (!json["albums"].isArray()) {
            reply({}, "Непонятный ответ сервера");
            return;
        }
        Albums result;
        result.nextBefore = json["next_before"].toString();
        for (const QJsonValue &v : json["albums"].toArray()) {
            const QJsonObject a = v.toObject();
            result.albums.append({a["day"].toString(), a["count"].toInt(),
                                  absolute(a["cover_thumb_url"].toString())});
        }
        reply(result, {});
    });
}

void Api::init(const NewMedia &media, Reply<UploadTarget> reply) {
    const QJsonObject body{{"kind", media.video ? "video" : "photo"},
                           {"content_type", media.contentType},
                           {"size", media.size},
                           {"taken_at", media.takenAt},
                           {"thumb", media.thumb}};
    post("init", body, [reply](const QByteArray &data, const QString &error) {
        if (!error.isEmpty()) {
            reply({}, error);
            return;
        }
        const QJsonObject json = QJsonDocument::fromJson(data).object();
        const UploadTarget target{json["id"].toString(), json["upload_url"].toString(),
                                  json["thumb_upload_url"].toString()};
        if (target.id.isEmpty() || target.uploadUrl.isEmpty())
            reply({}, "Непонятный ответ сервера");
        else
            reply(target, {});
    });
}

void Api::complete(const QString &id, Done done) {
    post("complete", {{"id", id}},
         [done](const QByteArray &, const QString &error) { done(error); });
}

void Api::remove(const QString &id, Done done) {
    post("delete", {{"id", id}},
         [done](const QByteArray &, const QString &error) { done(error); });
}

} // namespace cm::media
