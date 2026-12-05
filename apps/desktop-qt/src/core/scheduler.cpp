#include "scheduler.h"

namespace cm {
namespace {

bool ready(const Deferral &d, qint64 nowMs) {
    return d.pending && !d.afterGame && nowMs >= d.untilMs;
}

} // namespace

Deferral &Reminders::of(Kind kind) {
    return kind == Kind::Exercises ? exercises : rest;
}

void Reminders::request(Kind kind) {
    of(kind) = {true, 0, false};
}

void Reminders::snooze(Kind kind, std::optional<int> minutes, qint64 nowMs) {
    if (minutes)
        of(kind) = {true, nowMs + *minutes * qint64(60'000), false};
    else
        of(kind) = {true, 0, true};
}

std::optional<Action> Planner::tick(Reminders &reminders, const Inputs &i) {
    const qint64 graceMs = i.graceMin * qint64(60'000);

    // A blocking game just closed: hold everything back for the grace period.
    // Starting a game again within it cancels the countdown.
    if (i.blocking)
        graceUntilMs_ = 0;
    else if (wasBlocking_)
        graceUntilMs_ = i.nowMs + graceMs;
    wasBlocking_ = i.blocking;

    // "Remind me later" waits for the game to close, then for the grace period.
    for (Deferral *d : {&reminders.exercises, &reminders.rest}) {
        if (d->afterGame && !i.anyGameRunning) {
            d->afterGame = false;
            d->untilMs = i.nowMs + graceMs;
        }
    }

    // The rest timer always runs while the user is active.
    if (!i.eyesBreakEnabled) {
        reminders.rest.pending = false;
        restSecs_ = 0;
    } else {
        if (!i.userIdle)
            restSecs_ += i.tickSecs;
        if (!reminders.rest.pending && restSecs_ >= i.breakIntervalMin * qint64(60)) {
            reminders.request(Kind::Rest);
            restSecs_ = 0;
        }
    }

    if (i.blocking || i.nowMs < graceUntilMs_ || i.overlayBusy)
        return std::nullopt;
    if (ready(reminders.exercises, i.nowMs)) {
        reminders.exercises.pending = false;
        return Action{Kind::Exercises, {}};
    }
    if (ready(reminders.rest, i.nowMs)) {
        reminders.rest.pending = false;
        restSecs_ = 0;
        return Action{Kind::Rest, i.casualPauseKey};
    }
    return std::nullopt;
}

} // namespace cm
