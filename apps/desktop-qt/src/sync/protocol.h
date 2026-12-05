#pragma once

#include "core/db.h"

#include <QJsonObject>

// JSON documents of the sync protocol (see `server/README.md`).
namespace cm::sync {

// Server address without a trailing slash. A pasted endpoint such as
// `http://host/api/sync` is reduced to `http://host`.
QString baseUrl(const QString &url);
// Address of the notification WebSocket.
QString wsUrl(const QString &serverUrl);

struct Changes {
    QList<DayRecord> days;
    QList<StepsRecord> steps;
    QList<HealthRecord> health;
    bool isEmpty() const { return days.isEmpty() && steps.isEmpty() && health.isEmpty(); }
};

struct Response {
    qint64 cursor = 0;
    Changes changes;
};

QJsonObject request(qint64 cursor, const Changes &dirty);
// Nothing if the body is not a sync answer.
std::optional<Response> parseResponse(const QByteArray &body);

} // namespace cm::sync
