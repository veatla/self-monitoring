#include "core/days.h"
#include "sync/protocol.h"
#include "sync/realtime.h"
#include "sync/sync_client.h"

#include <QJsonArray>
#include <QJsonDocument>
#include <QTcpServer>
#include <QTcpSocket>
#include <QTest>
#include <QWebSocketServer>

using namespace cm;

namespace {

// Answers every HTTP request with the same status and body, remembering the requests.
class FakeServer : public QTcpServer {
public:
    int status = 200;
    QByteArray body = R"({"cursor":7,"days":[],"steps":[],"health":[]})";
    bool silent = false;
    QList<QByteArray> requests;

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
                const QByteArray head = buffer->left(end).toLower();
                const qsizetype at = head.indexOf("content-length:");
                const qsizetype length =
                    at < 0 ? 0 : head.mid(at + 15).split('\r').first().trimmed().toLongLong();
                if (buffer->size() < end + 4 + length)
                    return;
                requests << *buffer;
                buffer->clear();
                if (silent)
                    return;
                socket->write("HTTP/1.1 " + QByteArray::number(status)
                              + " X\r\nContent-Type: application/json\r\nConnection: close\r\n"
                                "Content-Length: "
                              + QByteArray::number(body.size()) + "\r\n\r\n" + body);
                socket->disconnectFromHost();
            });
        });
    }

    QString url() const { return QString("http://127.0.0.1:%1").arg(serverPort()); }
    QJsonObject sent(int i) const {
        return QJsonDocument::fromJson(requests[i].mid(requests[i].indexOf("\r\n\r\n") + 4))
            .object();
    }
};

// Runs one round and returns its error.
QString syncAndWait(sync::Client &client) {
    std::optional<QString> result;
    client.sync([&](const QString &error) { result = error; });
    [&] { QTRY_VERIFY(result.has_value()); }();
    return result.value_or("timeout");
}

DayRecord dirtyDay() {
    DayRecord d;
    d.date = "2026-01-01";
    d.status = "done";
    d.updatedAt = 1'700'000'000'000;
    d.tasks = {{"a", "A", 3, true, false}};
    return d;
}

} // namespace

class SyncTest : public QObject {
    Q_OBJECT

private slots:
    void addresses() {
        QCOMPARE(sync::baseUrl("http://1.2.3.4"), "http://1.2.3.4");
        QCOMPARE(sync::baseUrl(" https://example.com/ "), "https://example.com");
        QCOMPARE(sync::baseUrl("http://204.168.245.42/api/sync"), "http://204.168.245.42");
        QCOMPARE(sync::baseUrl("https://example.com/api/"), "https://example.com");
        QCOMPARE(sync::baseUrl("https://example.com/sub/api/sync"), "https://example.com/sub");
        QCOMPARE(sync::wsUrl("http://1.2.3.4:8787"), "ws://1.2.3.4:8787/api/ws");
        QCOMPARE(sync::wsUrl(" https://example.com/api/sync "), "wss://example.com/api/ws");
    }

    void roundPushesDirtyDaysAndAppliesPulledOnes() {
        FakeServer server;
        server.body = R"({"cursor":7,"steps":[{"date":"2026-01-02","steps":900,"updated_at":5}],
            "days":[{"date":"2026-01-02","status":"skipped","weight_kg":null,"comment":"x",
                     "tasks":[],"updated_at":1700000000001}]})";
        auto db = Db::open(":memory:");
        QVERIFY(db);
        db->upsertDay(dirtyDay());
        sync::Client client(*db, server.url(), [] { return QString("secret"); });
        int pulled = 0;
        client.pulled = [&] { ++pulled; };

        QCOMPARE(syncAndWait(client), "");
        QVERIFY(server.requests[0].startsWith("POST /api/sync "));
        QVERIFY(server.requests[0].contains("Bearer secret"));
        QCOMPARE(server.sent(0)["cursor"].toInteger(), 0);
        const QJsonObject day = server.sent(0)["days"].toArray()[0].toObject();
        QCOMPARE(day["updated_at"].toInteger(), 1'700'000'000'000);
        QVERIFY(day["weight_kg"].isNull());
        QVERIFY(db->dirtyDays().isEmpty());
        QCOMPARE(db->day("2026-01-02")->updatedAt, 1'700'000'000'001);
        QCOMPARE(*db->day("2026-01-02")->steps, 900);
        QCOMPARE(*db->meta("sync_cursor"), "7");
        QCOMPARE(pulled, 1);

        QCOMPARE(syncAndWait(client), "");
        QCOMPARE(server.sent(1)["cursor"].toInteger(), 7);
    }

    void failedRoundKeepsChangesDirty() {
        FakeServer server;
        server.status = 401;
        auto db = Db::open(":memory:");
        db->upsertDay(dirtyDay());
        sync::Client client(*db, server.url(), [] { return QString("old"); });
        QCOMPARE(syncAndWait(client), "Неверный логин, пароль или токен");
        QCOMPARE(db->dirtyDays().size(), 1);
        server.status = 200;
        server.body = "<html></html>";
        QCOMPARE(syncAndWait(client), "Непонятный ответ сервера");
        QCOMPARE(db->dirtyDays().size(), 1);
    }

    void answerForAnotherAccountIsDropped() {
        FakeServer server;
        auto db = Db::open(":memory:");
        db->upsertDay(dirtyDay());
        QString token = "first";
        sync::Client client(*db, server.url(), [&] { return token; });
        bool done = false;
        client.sync([&](const QString &) { done = true; });
        token.clear();
        QTRY_VERIFY(done);
        QCOMPARE(db->dirtyDays().size(), 1);
        QVERIFY(!db->meta("sync_cursor"));
    }

    void loggedOutSendsNothing() {
        FakeServer server;
        auto db = Db::open(":memory:");
        sync::Client client(*db, server.url(), [] { return QString(); });
        QCOMPARE(syncAndWait(client), "");
        QVERIFY(server.requests.isEmpty());
    }

    void revokeSendsTheToken() {
        FakeServer server;
        auto db = Db::open(":memory:");
        sync::Client client(*db, server.url(), [] { return QString(); });
        client.revoke("secret");
        QTRY_VERIFY(!server.requests.isEmpty());
        QVERIFY(server.requests[0].startsWith("POST /api/logout "));
        QVERIFY(server.requests[0].contains("Bearer secret"));
    }

    void refreshGivesUpOnASilentServer() {
        FakeServer server;
        server.silent = true;
        auto db = Db::open(":memory:");
        sync::Client client(*db, server.url(), [] { return QString("t"); });
        int calls = 0;
        client.refresh(200, [&] { ++calls; });
        QCOMPARE(calls, 0);
        QTRY_COMPARE_WITH_TIMEOUT(calls, 1, 2000);
    }

    void loginReturnsTheToken() {
        FakeServer server;
        server.body = R"({"token":"abc"})";
        auto db = Db::open(":memory:");
        sync::Client client(*db, server.url(), [] { return QString(); });
        std::optional<QString> token;
        client.authenticate(" me ", "password1", true,
                            [&](const QString &t, const QString &) { token = t; });
        QTRY_VERIFY(token.has_value());
        QCOMPARE(*token, "abc");
        QVERIFY(server.requests[0].startsWith("POST /api/register "));
        QCOMPARE(server.sent(0)["username"].toString(), "me");
    }

    void realtimeSendsTheTokenAndDeliversEvents() {
        QWebSocketServer server("test", QWebSocketServer::NonSecureMode);
        QVERIFY(server.listen(QHostAddress::LocalHost));
        QByteArray authorization;
        std::unique_ptr<QWebSocket> peer;
        connect(&server, &QWebSocketServer::newConnection, this, [&] {
            peer.reset(server.nextPendingConnection());
            authorization = peer->request().rawHeader("Authorization");
            peer->sendTextMessage("days");
        });
        sync::Realtime realtime(QString("http://127.0.0.1:%1").arg(server.serverPort()),
                                [] { return QString("secret"); });
        QStringList events;
        realtime.event = [&](const QString &kind) { events << kind; };
        realtime.start();
        QTRY_COMPARE_WITH_TIMEOUT(events, QStringList{"days"}, 5000);
        QCOMPARE(authorization, "Bearer secret");
        // A dropped link comes back by itself.
        peer->close();
        QTRY_COMPARE_WITH_TIMEOUT(events.size(), 2, 10000);
    }
};

QTEST_GUILESS_MAIN(SyncTest)
#include "sync_test.moc"
