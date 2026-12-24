#include "update/updater.h"

#include <QCryptographicHash>
#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QTcpServer>
#include <QTcpSocket>
#include <QTemporaryDir>
#include <QTest>

using namespace cm::update;

namespace {

const QByteArray kInstaller = "new installer";

QByteArray sha(const QByteArray &data) {
    return QCryptographicHash::hash(data, QCryptographicHash::Sha256).toHex();
}

QByteArray release(const QString &tag, const QString &url, const QByteArray &digest) {
    const QJsonObject apk{{"name", "app.apk"}, {"digest", "sha256:00"}};
    const QJsonObject exe{{"name", "setup.exe"},
                          {"browser_download_url", url},
                          {"digest", "sha256:" + QString::fromLatin1(digest)}};
    return QJsonDocument(QJsonObject{{"tag_name", tag}, {"assets", QJsonArray{apk, exe}}}).toJson();
}

// Serves the release description on /latest and the installer on any other path.
class FakeGitHub : public QTcpServer {
public:
    QByteArray digest = sha(kInstaller);

    FakeGitHub() {
        listen(QHostAddress::LocalHost);
        connect(this, &QTcpServer::newConnection, this, [this] {
            QTcpSocket *socket = nextPendingConnection();
            connect(socket, &QTcpSocket::readyRead, this, [this, socket] {
                const QByteArray head = socket->readAll();
                const QByteArray body = head.startsWith("GET /latest")
                    ? release("v2.0.0", url("/setup.exe").toString(), digest)
                    : kInstaller;
                socket->write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: "
                              + QByteArray::number(body.size()) + "\r\n\r\n" + body);
                socket->disconnectFromHost();
            });
        });
    }

    QUrl url(const QString &path) const {
        return QUrl(QString("http://127.0.0.1:%1%2").arg(serverPort()).arg(path));
    }
};

} // namespace

class UpdateTest : public QObject {
    Q_OBJECT
private slots:
    void picksOnlyNewerReleases() {
        const QByteArray json = release("v1.10.0", "https://example.com/setup.exe", "AB");
        const auto found = newerRelease(json, QVersionNumber(1, 9, 3), ".exe");
        QVERIFY(found);
        QCOMPARE(found->url, QUrl("https://example.com/setup.exe"));
        QCOMPARE(found->sha256, QByteArray("ab"));
        QVERIFY(!newerRelease(json, QVersionNumber(1, 10), ".exe"));
        QVERIFY(!newerRelease(json, QVersionNumber(2, 0, 0), ".exe"));
        QVERIFY(!newerRelease(json, QVersionNumber(1, 0), ".msi"));
        QVERIFY(!newerRelease("not json", QVersionNumber(1, 0), ".exe"));
    }

    void downloadsVerifiedInstaller() {
        FakeGitHub server;
        QTemporaryDir dir;
        Updater updater(server.url("/latest"), QVersionNumber(1, 0), dir.filePath("update"));
        QString path;
        updater.ready = [&](const QString &ready) { path = ready; };
        updater.check();
        QTRY_VERIFY(!path.isEmpty());
        QFile file(path);
        QVERIFY(file.open(QIODevice::ReadOnly));
        QCOMPARE(file.readAll(), kInstaller);
    }

    void checksAnnouncedReleasesOnce() {
        FakeGitHub server;
        QTemporaryDir dir;
        Updater updater(server.url("/latest"), QVersionNumber(1, 0), dir.filePath("update"));
        int downloads = 0;
        updater.ready = [&](const QString &) { ++downloads; };
        updater.announced("1.0.0");
        updater.announced("2.0.0");
        updater.announced("2.0.0"); // already in progress
        QTRY_COMPARE(downloads, 1);
        updater.announced("2.0.0"); // already downloaded
        QTest::qWait(200);
        QCOMPARE(downloads, 1);
    }

    void rejectsWrongChecksum() {
        FakeGitHub server;
        server.digest = sha("something else");
        QTemporaryDir dir;
        Updater updater(server.url("/latest"), QVersionNumber(1, 0), dir.filePath("update"));
        QString error;
        bool ready = false;
        updater.ready = [&](const QString &) { ready = true; };
        updater.finished = [&](const QString &e) { error = e; };
        updater.check();
        QTRY_VERIFY(!error.isEmpty());
        QVERIFY(!ready);
        QVERIFY(!QFile::exists(dir.filePath("update/control-myself-setup.exe")));
    }
};

QTEST_GUILESS_MAIN(UpdateTest)
#include "update_test.moc"
