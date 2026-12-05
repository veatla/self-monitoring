#pragma once

#include <QJsonObject>
#include <QList>
#include <QNetworkAccessManager>
#include <QObject>

#include <functional>

// Gallery requests. They only talk to the sync server, which owns the B2 keys and
// returns presigned URLs.
namespace cm::media {

struct Item {
    QString id;
    bool video = false;
    qint64 size = 0;
    qint64 takenAt = 0; // capture time, ms since epoch
    QString url;        // presigned URL of the original, valid for about an hour
    QString thumbUrl;   // never changes for a file, so it is cached on disk
};

struct Page {
    QList<Item> items;
    QJsonValue nextBefore; // null when there is nothing older
};

struct Album {
    QString day; // local day, YYYY-MM-DD
    int count = 0;
    QString coverThumbUrl;
};

struct Albums {
    QList<Album> albums;
    QString nextBefore; // empty when there is nothing older
};

struct NewMedia {
    bool video = false;
    QString contentType;
    qint64 size = 0;
    qint64 takenAt = 0;
    bool thumb = false; // a preview will be uploaded too (videos only)
};

struct UploadTarget {
    QString id;
    QString uploadUrl;
    QString thumbUploadUrl;
};

class Api : public QObject {
public:
    // Gives the current token, empty when not logged in.
    using Token = std::function<QString()>;
    // `error` is empty on success.
    template <typename T> using Reply = std::function<void(const T &, const QString &error)>;
    using Done = std::function<void(const QString &error)>;

    Api(QString serverUrl, Token token);

    QString token() const { return token_(); }

    // One page of the gallery, newest first. A non-empty `day` limits it to that album.
    void list(const QJsonValue &before, const QString &day, Reply<Page> reply);
    void albums(const QString &before, Reply<Albums> reply);
    void init(const NewMedia &media, Reply<UploadTarget> reply);
    void complete(const QString &id, Done done);
    void remove(const QString &id, Done done);

private:
    void post(const QString &path, const QJsonObject &body,
              std::function<void(const QByteArray &, const QString &)> reply);
    // Preview URLs come from the server as paths.
    QString absolute(const QString &url) const;

    QString baseUrl_;
    Token token_;
    QNetworkAccessManager network_;
};

} // namespace cm::media
