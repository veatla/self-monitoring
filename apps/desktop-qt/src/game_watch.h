#pragma once

#include "controller.h"
#include "core/scheduler.h"

#include <QDate>
#include <QTimer>

#include <optional>

// Polls the system every couple of seconds (foreground window, running game
// processes, user idle time), feeds that to the planner and asks about unknown
// fullscreen apps once they are closed.
class GameWatch : public QObject {
public:
    explicit GameWatch(Controller &app);

private:
    struct Tracked {
        unsigned long pid;
        QString exe;
        bool seenFullscreen = false;
        int activeSecs = 0; // time spent in the foreground
    };

    void tick();

    Controller &app_;
    QTimer timer_;
    cm::Planner planner_;
    std::optional<Tracked> tracked_;
    QDate exercisesDay_; // day on which the scheduled exercises were already requested
};
