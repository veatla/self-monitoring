#pragma once

#include <QJsonObject>
#include <QList>
#include <QString>
#include <QStringList>
#include <QTime>

// Settings model stored in `settings.json`, same keys as the Tauri app.
namespace cm {

// The only sync server the app talks to.
inline const QString kServerUrl = QStringLiteral("https://vod.gand.one");

struct Task {
    QString id;
    QString title;
    int count = 0;
};

enum class GameKind {
    // Requires constant attention (Dota, Deadlock): nothing is shown during the game.
    Focus,
    // Does not need constant attention (Minecraft): the rest appears as usual.
    Casual,
};

struct Game {
    QString exe; // executable file name, e.g. `dota2.exe`
    GameKind kind = GameKind::Focus;
    QString pauseKey; // pressed by the user before the rest overlay
};

struct Settings {
    QList<Task> tasks{{"squats", "Приседания", 15}, {"pushups", "Отжимания", 10}};
    QList<Game> games;
    QStringList ignoredExes; // the user said these are not games
    QStringList fullscreenExclusions{"chrome.exe", "msedge.exe",   "firefox.exe",
                                     "vlc.exe",    "powerpnt.exe", "explorer.exe"};
    QStringList excludedUsers{"Guest", "Гость"};
    QString exerciseTime = "22:00"; // local HH:MM from which exercises are shown
    bool eyesBreakEnabled = true;
    int breakIntervalMin = 20;
    int breakDurationSec = 20;
    int gameGraceMin = 5; // wait after a Focus game is closed
    QString toggleHotkey = "Ctrl+Alt+E";
    QString emergencyHotkey = "Ctrl+Alt+Shift+Q";
    QString serverUrl = kServerUrl;
    QString syncUsername;
    QString syncToken;
    int stepsGoal = 10000;
    // Keys this version does not know about; written back untouched.
    QJsonObject unknown;

    static Settings fromJson(const QJsonObject &json);
    QJsonObject toJson() const;

    // A missing or broken file gives the defaults.
    static Settings load(const QString &path);
    bool save(const QString &path) const;

    // True once `now` has reached `exerciseTime` (an invalid value counts as 22:00).
    bool exerciseTimeReached(const QTime &now) const;
    const Game *findGame(const QString &exe) const;
    bool isUserExcluded(const QString &user) const;
};

} // namespace cm
