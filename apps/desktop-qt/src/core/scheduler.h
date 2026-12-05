#pragma once

#include <QString>

#include <optional>

// Decides when the exercises and the eye rest are shown.
//
// The rest timer always runs while the user is active. A reminder that comes due
// while a "blocking" game runs (a Focus game or an unknown fullscreen app) is held
// back and shown only after the game has been closed for the grace period, so
// restarting a crashed game does not bring the overlay up in between. The user can
// also snooze a reminder for a fixed time or until the game closes.
namespace cm {

struct Deferral {
    bool pending = false;   // waiting to be shown
    qint64 untilMs = 0;     // not before this time (ms since epoch)
    bool afterGame = false; // wait until no game is running; the grace period starts then
};

enum class Kind { Exercises, Rest };

struct Reminders {
    Deferral exercises;
    Deferral rest;

    // Queues a reminder to be shown as soon as nothing blocks it.
    void request(Kind kind);
    // "Напомнить через N минут", or no value for "Напомнить потом" (after the game).
    void snooze(Kind kind, std::optional<int> minutes, qint64 nowMs);

private:
    Deferral &of(Kind kind);
};

struct Action {
    Kind kind;
    // Set for a Casual game in the foreground: the user presses this key to pause
    // the game, and only then the rest screen covers the monitor.
    QString pauseKey;
};

struct Inputs {
    qint64 nowMs = 0;
    int tickSecs = 0;
    bool userIdle = false;       // no input for a while: the rest timer does not advance
    bool blocking = false;       // a Focus game or an unknown fullscreen app is running
    bool anyGameRunning = false; // any listed game or fullscreen app (Casual ones too)
    QString casualPauseKey;      // of the Casual game in the foreground, if there is one
    bool overlayBusy = false;    // an exercises or rest overlay is already on screen
    bool eyesBreakEnabled = true;
    int breakIntervalMin = 20;
    int graceMin = 5;
};

class Planner {
public:
    std::optional<Action> tick(Reminders &reminders, const Inputs &inputs);

private:
    qint64 restSecs_ = 0;
    bool wasBlocking_ = false;
    qint64 graceUntilMs_ = 0;
};

} // namespace cm
