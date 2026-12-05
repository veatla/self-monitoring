#include "settings.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QSaveFile>

namespace cm {
namespace {

// Each reader removes the key, so whatever is left over is unknown.
void read(QJsonObject &json, const char *key, QString &out) {
    const QJsonValue v = json.take(QLatin1String(key));
    if (v.isString())
        out = v.toString();
}

void read(QJsonObject &json, const char *key, int &out) {
    const QJsonValue v = json.take(QLatin1String(key));
    if (v.isDouble())
        out = v.toInt(out);
}

void read(QJsonObject &json, const char *key, bool &out) {
    const QJsonValue v = json.take(QLatin1String(key));
    if (v.isBool())
        out = v.toBool();
}

void read(QJsonObject &json, const char *key, QStringList &out) {
    const QJsonValue v = json.take(QLatin1String(key));
    if (!v.isArray())
        return;
    out.clear();
    for (const QJsonValue &item : v.toArray())
        out << item.toString();
}

} // namespace

Settings Settings::fromJson(const QJsonObject &source) {
    Settings s;
    QJsonObject json = source;

    const QJsonValue tasks = json.take(QLatin1String("tasks"));
    if (tasks.isArray()) {
        s.tasks.clear();
        for (const QJsonValue &v : tasks.toArray()) {
            const QJsonObject t = v.toObject();
            s.tasks.append({t["id"].toString(), t["title"].toString(), t["count"].toInt()});
        }
    }
    const QJsonValue games = json.take(QLatin1String("games"));
    for (const QJsonValue &v : games.toArray()) {
        const QJsonObject g = v.toObject();
        const GameKind kind = g["kind"].toString() == "casual" ? GameKind::Casual : GameKind::Focus;
        s.games.append({g["exe"].toString(), kind, g["pause_key"].toString()});
    }

    read(json, "ignored_exes", s.ignoredExes);
    read(json, "fullscreen_exclusions", s.fullscreenExclusions);
    read(json, "excluded_users", s.excludedUsers);
    read(json, "exercise_time", s.exerciseTime);
    read(json, "eyes_break_enabled", s.eyesBreakEnabled);
    read(json, "break_interval_min", s.breakIntervalMin);
    read(json, "break_duration_sec", s.breakDurationSec);
    read(json, "game_grace_min", s.gameGraceMin);
    read(json, "toggle_hotkey", s.toggleHotkey);
    read(json, "emergency_hotkey", s.emergencyHotkey);
    read(json, "sync_username", s.syncUsername);
    read(json, "sync_token", s.syncToken);
    read(json, "steps_goal", s.stepsGoal);
    // The address is not configurable: drop whatever an older version saved.
    json.remove(QLatin1String("server_url"));
    s.unknown = json;
    return s;
}

QJsonObject Settings::toJson() const {
    QJsonArray taskList;
    for (const Task &t : tasks)
        taskList.append(QJsonObject{{"id", t.id}, {"title", t.title}, {"count", t.count}});
    QJsonArray gameList;
    for (const Game &g : games)
        gameList.append(QJsonObject{{"exe", g.exe},
                                    {"kind", g.kind == GameKind::Casual ? "casual" : "focus"},
                                    {"pause_key", g.pauseKey}});

    QJsonObject json = unknown;
    json["tasks"] = taskList;
    json["games"] = gameList;
    json["ignored_exes"] = QJsonArray::fromStringList(ignoredExes);
    json["fullscreen_exclusions"] = QJsonArray::fromStringList(fullscreenExclusions);
    json["excluded_users"] = QJsonArray::fromStringList(excludedUsers);
    json["exercise_time"] = exerciseTime;
    json["eyes_break_enabled"] = eyesBreakEnabled;
    json["break_interval_min"] = breakIntervalMin;
    json["break_duration_sec"] = breakDurationSec;
    json["game_grace_min"] = gameGraceMin;
    json["toggle_hotkey"] = toggleHotkey;
    json["emergency_hotkey"] = emergencyHotkey;
    json["server_url"] = serverUrl;
    json["sync_username"] = syncUsername;
    json["sync_token"] = syncToken;
    json["steps_goal"] = stepsGoal;
    return json;
}

Settings Settings::load(const QString &path) {
    QFile file(path);
    if (!file.open(QIODevice::ReadOnly))
        return {};
    return fromJson(QJsonDocument::fromJson(file.readAll()).object());
}

bool Settings::save(const QString &path) const {
    QDir().mkpath(QFileInfo(path).absolutePath());
    QSaveFile file(path);
    if (!file.open(QIODevice::WriteOnly))
        return false;
    file.write(QJsonDocument(toJson()).toJson(QJsonDocument::Indented));
    return file.commit();
}

bool Settings::exerciseTimeReached(const QTime &now) const {
    QTime at = QTime::fromString(exerciseTime.trimmed(), "H:mm");
    if (!at.isValid())
        at = QTime(22, 0);
    return now >= at;
}

const Game *Settings::findGame(const QString &exe) const {
    for (const Game &g : games)
        if (g.exe.compare(exe, Qt::CaseInsensitive) == 0)
            return &g;
    return nullptr;
}

bool Settings::isUserExcluded(const QString &user) const {
    return excludedUsers.contains(user, Qt::CaseInsensitive);
}

} // namespace cm
