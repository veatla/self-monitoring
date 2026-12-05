#pragma once

#include <QElapsedTimer>
#include <QObject>
#include <QTimer>
#include <QWebSocket>

#include <functional>

namespace cm::sync {

// Keeps a WebSocket to the sync server (`/api/ws`). The server only says that
// something changed; the data itself is pulled through the regular sync.
class Realtime : public QObject {
public:
    using Token = std::function<QString()>;

    Realtime(QString serverUrl, Token token);
    ~Realtime() override;

    // `days`, `media` or `all`.
    std::function<void(const QString &kind)> event;
    // Also a chance to catch up with whatever changed while the link was down.
    std::function<void()> connected;

    void start();

private:
    void tick();
    void scheduleRetry();

    QString url_;
    Token token_;
    QString usedToken_; // of the current connection
    int delayMs_;
    QElapsedTimer clock_;
    qint64 nextAttemptMs_ = 0;
    qint64 startedMs_ = 0;
    qint64 lastSeenMs_ = 0;
    qint64 lastPingMs_ = 0;
    QTimer timer_;
    QWebSocket socket_;
};

} // namespace cm::sync
