#include "realtime.h"

#include "protocol.h"

#include <QNetworkRequest>

#include <algorithm>

namespace cm::sync {
namespace {

constexpr int kRetryMinMs = 2'000;
constexpr int kRetryMaxMs = 60'000;
constexpr int kPingMs = 25'000;
// Nothing from the server for longer than this means a dead link (or the PC slept).
constexpr int kSilenceMs = 70'000;
constexpr int kConnectMs = 15'000;

} // namespace

Realtime::Realtime(QString serverUrl, Token token)
    : url_(wsUrl(serverUrl)), token_(std::move(token)), delayMs_(kRetryMinMs) {
    clock_.start();
    timer_.setInterval(1000);
    connect(&timer_, &QTimer::timeout, this, [this] { tick(); });

    connect(&socket_, &QWebSocket::connected, this, [this] {
        delayMs_ = kRetryMinMs;
        lastSeenMs_ = lastPingMs_ = clock_.elapsed();
        if (connected)
            connected();
    });
    connect(&socket_, &QWebSocket::textMessageReceived, this, [this](const QString &text) {
        lastSeenMs_ = clock_.elapsed();
        if (event)
            event(text);
    });
    connect(&socket_, &QWebSocket::pong, this, [this] { lastSeenMs_ = clock_.elapsed(); });
    connect(&socket_, &QWebSocket::stateChanged, this, [this](QAbstractSocket::SocketState state) {
        if (state == QAbstractSocket::UnconnectedState)
            scheduleRetry();
    });
}

Realtime::~Realtime() {
    // Closing the socket during destruction must not call back into us.
    socket_.disconnect(this);
}

void Realtime::start() {
    timer_.start();
    tick();
}

void Realtime::scheduleRetry() {
    nextAttemptMs_ = clock_.elapsed() + delayMs_;
    delayMs_ = std::min(delayMs_ * 2, kRetryMaxMs);
}

void Realtime::tick() {
    const QString token = token_();
    const qint64 now = clock_.elapsed();
    const auto state = socket_.state();

    if (state != QAbstractSocket::UnconnectedState) {
        if (token != usedToken_) {
            // Logged out or switched accounts: reconnect without waiting.
            socket_.abort();
            delayMs_ = kRetryMinMs;
            nextAttemptMs_ = 0;
        } else if (state == QAbstractSocket::ConnectedState) {
            if (now - lastSeenMs_ > kSilenceMs) {
                socket_.abort();
            } else if (now - lastPingMs_ >= kPingMs) {
                lastPingMs_ = now;
                socket_.ping();
            }
        } else if (now - startedMs_ > kConnectMs) {
            socket_.abort();
        }
        return;
    }

    if (token.isEmpty() || now < nextAttemptMs_)
        return;
    usedToken_ = token;
    startedMs_ = now;
    QNetworkRequest request{QUrl(url_)};
    request.setRawHeader("Authorization", "Bearer " + token.toUtf8());
    socket_.open(request);
}

} // namespace cm::sync
