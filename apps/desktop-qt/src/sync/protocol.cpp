#include "protocol.h"

#include <QJsonArray>
#include <QJsonDocument>

namespace cm::sync {
namespace {

QJsonObject dayToJson(const DayRecord &d) {
    QJsonArray tasks;
    for (const DayTask &t : d.tasks)
        tasks.append(QJsonObject{{"id", t.id},
                                 {"title", t.title},
                                 {"count", t.count},
                                 {"done", t.done},
                                 {"extra", t.extra}});
    return {{"date", d.date},
            {"status", d.status},
            {"weight_kg", d.weightKg ? QJsonValue(*d.weightKg) : QJsonValue()},
            {"comment", d.comment},
            {"tasks", tasks},
            {"updated_at", d.updatedAt}};
}

DayRecord dayFromJson(const QJsonObject &json) {
    DayRecord d;
    d.date = json["date"].toString();
    d.status = json["status"].toString();
    if (json["weight_kg"].isDouble())
        d.weightKg = json["weight_kg"].toDouble();
    d.comment = json["comment"].toString();
    for (const QJsonValue &v : json["tasks"].toArray()) {
        const QJsonObject t = v.toObject();
        d.tasks.append({t["id"].toString(), t["title"].toString(), t["count"].toInt(),
                        t["done"].toBool(), t["extra"].toBool()});
    }
    d.updatedAt = json["updated_at"].toInteger();
    return d;
}

} // namespace

QString baseUrl(const QString &url) {
    QString base = url.trimmed();
    while (base.endsWith('/'))
        base.chop(1);
    for (const char *suffix : {"/api/sync", "/api/login", "/api/register", "/api"}) {
        if (base.endsWith(QLatin1String(suffix))) {
            base.chop(qstrlen(suffix));
            break;
        }
    }
    return base;
}

QString wsUrl(const QString &serverUrl) {
    const QString base = baseUrl(serverUrl);
    if (base.startsWith("https://"))
        return "wss://" + base.mid(8) + "/api/ws";
    if (base.startsWith("http://"))
        return "ws://" + base.mid(7) + "/api/ws";
    return "ws://" + base + "/api/ws";
}

QJsonObject request(qint64 cursor, const Changes &dirty) {
    QJsonArray days, steps, health;
    for (const DayRecord &d : dirty.days)
        days.append(dayToJson(d));
    for (const StepsRecord &s : dirty.steps)
        steps.append(QJsonObject{{"date", s.date}, {"steps", s.steps}, {"updated_at", s.updatedAt}});
    for (const HealthRecord &h : dirty.health)
        health.append(QJsonObject{{"date", h.date}, {"data", h.data}, {"updated_at", h.updatedAt}});
    return {{"cursor", cursor}, {"days", days}, {"steps", steps}, {"health", health}};
}

std::optional<Response> parseResponse(const QByteArray &body) {
    const QJsonObject json = QJsonDocument::fromJson(body).object();
    if (!json["cursor"].isDouble() || !json["days"].isArray() || !json["steps"].isArray())
        return std::nullopt;
    Response r;
    r.cursor = json["cursor"].toInteger();
    for (const QJsonValue &v : json["days"].toArray())
        r.changes.days.append(dayFromJson(v.toObject()));
    for (const QJsonValue &v : json["steps"].toArray()) {
        const QJsonObject s = v.toObject();
        r.changes.steps.append(
            {s["date"].toString(), s["steps"].toInteger(), s["updated_at"].toInteger()});
    }
    // Absent in answers from servers that predate health metrics.
    for (const QJsonValue &v : json["health"].toArray()) {
        const QJsonObject h = v.toObject();
        r.changes.health.append(
            {h["date"].toString(), h["data"].toObject(), h["updated_at"].toInteger()});
    }
    return r;
}

} // namespace cm::sync
