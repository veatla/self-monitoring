#pragma once

#include "core/db.h"

#include <QNetworkAccessManager>
#include <QObject>
#include <QTimer>

#include <functional>

class QNetworkReply;

namespace cm::sync {

// Client side of the sync protocol: whole day documents are pushed when dirty and
// everything newer than the cursor is pulled. Rounds never overlap.
class Client : public QObject {
public:
    // `error` is empty on success.
    using Done = std::function<void(const QString &error)>;
    using LoggedIn = std::function<void(const QString &token, const QString &error)>;
    // Gives the current token, empty when not logged in.
    using Token = std::function<QString()>;

    Client(Db &db, QString serverUrl, Token token);

    // Called after a round brought something from the server.
    std::function<void()> pulled;

    // Syncs now, or right after the round in progress. Succeeds at once when not logged in.
    void sync(Done done = {});
    // Syncs and calls `then` when done, or after `budgetMs` if the server is slow.
    void refresh(int budgetMs, std::function<void()> then);
    // Syncs now and then every few minutes.
    void startPeriodic();

    // Logs in or registers. The caller stores the token.
    void authenticate(const QString &username, const QString &password, bool registerAccount,
                      LoggedIn done);
    // Asks the server to revoke a token. Best effort: nothing waits for it.
    void revoke(const QString &token);
    // Forgets how far this account was pulled.
    void resetCursor();

private:
    void startRound();
    void finishRound(const QList<Done> &waiting, const QString &error);

    Db &db_;
    QString baseUrl_;
    Token token_;
    QList<Done> queue_;
    bool requested_ = false; // a round is wanted
    bool running_ = false;
    QTimer periodic_;
    // Last member: destroyed first, while the rest is still alive.
    QNetworkAccessManager network_;
};

} // namespace cm::sync
