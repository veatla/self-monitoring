#include "media/media_api.h"
#include "ui/gallery_page.h"
#include "ui/tile_grid.h"
#include "media/uploader.h"
#include "media/video_thumb.h"

#include <QFile>
#include <QImage>
#include <QJsonArray>
#include <QJsonDocument>
#include <QTcpServer>
#include <QTcpSocket>
#include <QTemporaryDir>
#include <QTest>

using namespace cm::media;

namespace {

struct Request {
    QByteArray head;
    QByteArray body;
};

QByteArray toJson(const QJsonObject &json) {
    return QJsonDocument(json).toJson(QJsonDocument::Compact);
}

// Plays both the sync server and the storage.
class FakeServer : public QTcpServer {
public:
    QList<Request> requests;
    QList<int> putStatuses; // consumed one per PUT, then 200
    bool silentPut = false;
    // When set, the list answers with these files, two per page, instead of the fixed one.
    std::optional<QStringList> files;

    FakeServer() {
        listen(QHostAddress::LocalHost);
        connect(this, &QTcpServer::newConnection, this, [this] {
            QTcpSocket *socket = nextPendingConnection();
            auto buffer = std::make_shared<QByteArray>();
            connect(socket, &QTcpSocket::readyRead, this, [this, socket, buffer] {
                buffer->append(socket->readAll());
                const qsizetype end = buffer->indexOf("\r\n\r\n");
                if (end < 0)
                    return;
                const QByteArray head = buffer->left(end);
                const QByteArray lower = head.toLower();
                const qsizetype at = lower.indexOf("content-length:");
                const qsizetype length =
                    at < 0 ? 0 : lower.mid(at + 15).split('\r').first().trimmed().toLongLong();
                if (buffer->size() < end + 4 + length)
                    return;
                const Request request{head, buffer->mid(end + 4, length)};
                buffer->clear();
                requests << request;
                answer(socket, request);
            });
        });
    }

    QString url() const { return QString("http://127.0.0.1:%1").arg(serverPort()); }
    QStringList lines() const {
        QStringList result;
        for (const Request &r : requests)
            result << QString::fromLatin1(r.head.split('\r').first().chopped(9));
        return result;
    }

private:
    void answer(QTcpSocket *socket, const Request &r) {
        int status = 200;
        QByteArray body = "{}";
        if (r.head.startsWith("PUT")) {
            if (silentPut)
                return;
            if (!putStatuses.isEmpty())
                status = putStatuses.takeFirst();
        } else if (r.head.contains("/api/media/init")) {
            body = toJson({{"id", "m1"},
                           {"upload_url", url() + "/put/file?sig=a%2Fb"},
                           {"thumb_upload_url", QJsonValue()}});
        } else if (r.head.contains("/api/media/list") && files) {
            const QJsonObject sent = QJsonDocument::fromJson(r.body).object();
            const int from = sent["before"].toObject()["n"].toInt();
            QJsonArray items;
            for (const QString &id : files->mid(from, 2))
                // The name is the capture time: `9` is newer than `8`.
                items.append(QJsonObject{{"id", id}, {"taken_at", id.toLongLong() * 1000}});
            const bool more = from + 2 < files->size();
            const QJsonObject next{{"taken_at", 0}, {"n", from + 2}};
            body = toJson({{"items", items},
                           {"next_before", more ? QJsonValue(next) : QJsonValue()}});
        } else if (r.head.contains("/api/media/list")) {
            const QJsonObject item{{"id", "a"},
                                   {"kind", "video"},
                                   {"size", 5},
                                   {"taken_at", 1700000000000},
                                   {"url", "https:" "//b2/a"},
                                   {"thumb_url", "/api/media/thumb/a?sig=1"}};
            body = toJson({{"items", QJsonArray{item}},
                           {"next_before", QJsonObject{{"taken_at", 1700000000000}, {"n", 3}}}});
        } else if (r.head.contains("/api/media/delete")) {
            status = 502;
        }
        socket->write("HTTP/1.1 " + QByteArray::number(status)
                      + " X\r\nConnection: close\r\nContent-Length: "
                      + QByteArray::number(body.size()) + "\r\n\r\n" + body);
        socket->disconnectFromHost();
    }
};

QString writePhoto(const QTemporaryDir &dir, const QString &name) {
    QFile file(dir.filePath(name));
    if (file.open(QIODevice::WriteOnly))
        file.write("bytes");
    return file.fileName();
}

// Tiles on screen across all days.
qsizetype shownTiles(const GalleryPage &page) {
    qsizetype count = 0;
    for (QWidget *grid : page.findChildren<QWidget *>("grid"))
        if (!grid->isHidden())
            count += static_cast<ui::TileGrid *>(grid)->count();
    return count;
}

} // namespace

class MediaTest : public QObject {
    Q_OBJECT

private slots:
    void listParsesItemsAndMakesPreviewUrlsAbsolute() {
        FakeServer server;
        Api api(server.url(), [] { return QString("t"); });
        std::optional<Page> page;
        api.list({}, "2026-01-01", [&](const Page &p, const QString &) { page = p; });
        QTRY_VERIFY(page.has_value());
        QCOMPARE(page->items.size(), 1);
        QVERIFY(page->items[0].video);
        QCOMPARE(page->items[0].thumbUrl, server.url() + "/api/media/thumb/a?sig=1");
        QCOMPARE(page->nextBefore["n"].toInt(), 3);
        const QJsonObject sent = QJsonDocument::fromJson(server.requests[0].body).object();
        QCOMPARE(sent["day"].toString(), "2026-01-01");
        QVERIFY(sent["before"].isNull());
        QVERIFY(server.requests[0].head.contains("Bearer t"));
    }

    void errorsAreExplained() {
        FakeServer server;
        Api api(server.url(), [] { return QString("t"); });
        std::optional<QString> result;
        api.remove("a", [&](const QString &error) { result = error; });
        QTRY_VERIFY(result.has_value());
        QCOMPARE(*result, "Хранилище медиа не удалило файл, попробуйте ещё раз");
    }

    void uploadGoesThroughInitPutAndComplete() {
        FakeServer server;
        server.putStatuses = {503};
        Api api(server.url(), [] { return QString("t"); });
        Uploader uploader(api);
        uploader.retryDelaysMs = {10};
        int uploaded = 0;
        uploader.uploaded = [&] { ++uploaded; };
        QTemporaryDir dir;
        uploader.add({writePhoto(dir, "a.JPG")});
        QTRY_COMPARE(uploaded, 1);
        QVERIFY(uploader.uploads().isEmpty());
        QCOMPARE(server.lines(),
                 (QStringList{"POST /api/media/init", "PUT /put/file?sig=a%2Fb",
                              "PUT /put/file?sig=a%2Fb", "POST /api/media/complete"}));
        QCOMPARE(server.requests[2].body, "bytes");
        QVERIFY(server.requests[2].head.toLower().contains("content-type: image/jpeg"));
        QVERIFY(!server.requests[2].head.toLower().contains("authorization"));
    }

    void clientErrorsAreNotRetriedAndCanBeRetriedByHand() {
        FakeServer server;
        server.putStatuses = {403};
        Api api(server.url(), [] { return QString("t"); });
        Uploader uploader(api);
        QTemporaryDir dir;
        uploader.add({writePhoto(dir, "a.png")});
        QTRY_VERIFY(!uploader.uploads().isEmpty() && !uploader.uploads()[0].error.isEmpty());
        QCOMPARE(uploader.uploads()[0].error, "Хранилище ответило кодом 403");
        QCOMPARE(server.requests.size(), 2);
        uploader.retry(uploader.uploads()[0].id);
        QTRY_VERIFY(uploader.uploads().isEmpty());
    }

    void unsupportedFileFailsAndTheQueueGoesOn() {
        FakeServer server;
        Api api(server.url(), [] { return QString("t"); });
        Uploader uploader(api);
        QTemporaryDir dir;
        uploader.add({writePhoto(dir, "a.txt"), writePhoto(dir, "b.jpg")});
        QTRY_COMPARE(uploader.uploads().size(), 1);
        QTRY_VERIFY(!uploader.uploads()[0].error.isEmpty());
        QTRY_VERIFY(server.lines().contains("POST /api/media/complete"));
    }

    void cancelStopsTheCurrentUploadAndStartsTheNext() {
        FakeServer server;
        server.silentPut = true;
        Api api(server.url(), [] { return QString("t"); });
        Uploader uploader(api);
        QTemporaryDir dir;
        uploader.add({writePhoto(dir, "a.jpg"), writePhoto(dir, "b.jpg")});
        QTRY_COMPARE(server.requests.size(), 2);
        // The first added file is last in the newest-first list.
        uploader.cancel(uploader.uploads().last().id);
        QCOMPARE(uploader.uploads().size(), 1);
        QTRY_COMPARE(server.requests.size(), 4);
        uploader.cancelAll();
        QVERIFY(uploader.uploads().isEmpty());
        QTest::qWait(100);
        QCOMPARE(server.requests.size(), 4);
    }

    void filesDeletedElsewhereDisappear() {
        FakeServer server;
        server.files = QStringList{"9", "8", "7", "6", "5"};
        Api api(server.url(), [] { return QString("t"); });
        Uploader uploader(api);
        GalleryPage page(api, uploader, {});
        page.resize(600, 600);
        page.show();
        QTRY_COMPARE(shownTiles(page), 5); // three pages
        // Deleted on the phone: one on the first page and the oldest one.
        server.files = QStringList{"9", "7", "6"};
        page.mediaChanged();
        QTRY_COMPARE(shownTiles(page), 3);
        // Added elsewhere.
        server.files = QStringList{"10", "9", "7", "6"};
        page.mediaChanged();
        QTRY_COMPARE(shownTiles(page), 4);
        server.files = QStringList{};
        page.mediaChanged();
        QTRY_COMPARE(shownTiles(page), 0);
    }

    // Needs a real video: set CM_VIDEO to its path.
    void videoPreview() {
        const QString path = qEnvironmentVariable("CM_VIDEO");
        if (path.isEmpty())
            QSKIP("CM_VIDEO is not set");
        std::optional<QByteArray> jpeg;
        makeVideoThumb(path, this, [&](const QByteArray &data) { jpeg = data; });
        QTRY_VERIFY_WITH_TIMEOUT(jpeg.has_value(), 15000);
        const QImage image = QImage::fromData(*jpeg, "JPEG");
        QVERIFY(!image.isNull());
        QVERIFY(std::max(image.width(), image.height()) <= 360);
    }

    void brokenVideoGivesNoPreview() {
        QTemporaryDir dir;
        std::optional<QByteArray> jpeg;
        makeVideoThumb(writePhoto(dir, "broken.mp4"), this,
                       [&](const QByteArray &data) { jpeg = data; });
        QTRY_VERIFY_WITH_TIMEOUT(jpeg.has_value(), 15000);
        QVERIFY(jpeg->isEmpty());
    }
};

QTEST_MAIN(MediaTest)
#include "media_test.moc"
