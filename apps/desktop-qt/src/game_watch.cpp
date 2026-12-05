#include "game_watch.h"

#include "win/system.h"

#include <QCoreApplication>

#include <algorithm>

namespace {

constexpr int kTickSecs = 2;
// A fullscreen process must run this long to be worth asking about.
constexpr int kMinSecsToAsk = 60;
// No input for this long means the user is away and the rest timer pauses.
constexpr int kIdleAfterSecs = 300;

} // namespace

GameWatch::GameWatch(Controller &app) : app_(app) {
    timer_.setInterval(kTickSecs * 1000);
    connect(&timer_, &QTimer::timeout, this, [this] { tick(); });
    timer_.start();
}

void GameWatch::tick() {
    const cm::Settings &settings = app_.settings();

    const QDate date = QDate::currentDate();
    if (exercisesDay_ != date && settings.exerciseTimeReached(QTime::currentTime())) {
        exercisesDay_ = date;
        app_.requestExercisesIfDue();
    }

    // The tracked process ended: ask about it if it was an unknown fullscreen app.
    if (tracked_ && !win::isAlive(tracked_->pid)) {
        const bool known = settings.findGame(tracked_->exe)
            || settings.ignoredExes.contains(tracked_->exe, Qt::CaseInsensitive);
        if (!known && tracked_->seenFullscreen && tracked_->activeSecs >= kMinSecsToAsk)
            app_.showGamePrompt(tracked_->exe);
        tracked_.reset();
    }

    const auto fg = win::foreground();
    if (fg) {
        const bool excluded = fg->pid == static_cast<unsigned long>(QCoreApplication::applicationPid())
            || settings.fullscreenExclusions.contains(fg->exe, Qt::CaseInsensitive)
            || settings.ignoredExes.contains(fg->exe, Qt::CaseInsensitive);
        if (!excluded && (settings.findGame(fg->exe) || fg->fullscreen)) {
            if (!tracked_ || tracked_->pid != fg->pid)
                tracked_ = Tracked{fg->pid, fg->exe};
            tracked_->seenFullscreen |= fg->fullscreen;
            tracked_->activeSecs += kTickSecs;
        }
    }

    // Which listed games are running, in any window state.
    const QSet<QString> running = win::runningExes();
    const auto isRunning = [&](cm::GameKind kind) {
        return std::any_of(settings.games.cbegin(), settings.games.cend(), [&](const cm::Game &g) {
            return g.kind == kind && running.contains(g.exe.toLower());
        });
    };

    // A fullscreen app that is not a known Casual game counts as a Focus game.
    const bool fullscreenTracked = tracked_ && tracked_->seenFullscreen;
    bool trackedBlocks = false;
    if (fullscreenTracked) {
        const cm::Game *game = settings.findGame(tracked_->exe);
        trackedBlocks = !game || game->kind == cm::GameKind::Focus;
    }

    cm::Inputs inputs;
    inputs.nowMs = cm::nowMs();
    inputs.tickSecs = kTickSecs;
    inputs.userIdle = win::idleSecs() >= kIdleAfterSecs;
    inputs.blocking = isRunning(cm::GameKind::Focus) || trackedBlocks;
    inputs.anyGameRunning = inputs.blocking || isRunning(cm::GameKind::Casual) || fullscreenTracked;
    if (fg) {
        const cm::Game *game = settings.findGame(fg->exe);
        if (game && game->kind == cm::GameKind::Casual)
            inputs.casualPauseKey = game->pauseKey;
    }
    inputs.overlayBusy = app_.overlayBusy();
    inputs.eyesBreakEnabled = settings.eyesBreakEnabled;
    inputs.breakIntervalMin = settings.breakIntervalMin;
    inputs.graceMin = settings.gameGraceMin;
    app_.setGameRunning(inputs.anyGameRunning);

    const auto action = planner_.tick(app_.reminders(), inputs);
    if (!action)
        return;
    if (action->kind == cm::Kind::Exercises) {
        if (cm::days::isDayOpen(app_.db()))
            app_.showExercises();
    } else if (!action->pauseKey.isEmpty()) {
        app_.showRestAfterKey(action->pauseKey);
    } else {
        app_.showRest();
    }
}
