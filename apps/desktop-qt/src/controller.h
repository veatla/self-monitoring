#pragma once

#include "core/days.h"
#include "core/scheduler.h"
#include "overlay.h"

#include <QObject>
#include <QPointer>
#include <QTimer>

#include <functional>
#include <memory>

// The running app: settings, storage, pending reminders and everything on screen.
class Controller : public QObject {
public:
    Controller(cm::Db &db, cm::Settings settings, QString settingsPath);
    ~Controller() override;

    const cm::Settings &settings() const { return settings_; }
    cm::Db &db() { return db_; }
    cm::Reminders &reminders() { return reminders_; }
    void setGameRunning(bool running) { gameRunning_ = running; }
    bool overlayBusy() const { return exercises_.isActive() || rest_.isActive(); }

    // Called after the eye breaks setting changed.
    std::function<void(bool)> eyesBreakChanged;
    void setEyesBreak(bool enabled);
    void addGame(const cm::Game &game);
    void ignoreExe(const QString &exe);

    // Queues the exercises if they are due; the watcher shows them when nothing blocks.
    void requestExercisesIfDue();

    void showExercises();
    void showRest();
    // The rest of a Casual game: first its pause key, then the overlay.
    void showRestAfterKey(const QString &key);
    void showGamePrompt(const QString &exe);
    // Closes every locking window regardless of progress.
    void emergencyClose();

private:
    void save();
    void finishExercises();
    void finishRest();
    void closePauseHint();
    void snooze(cm::Kind kind, std::optional<int> minutes);
    QWidget *createExercises();
    QWidget *createRest();
    void reloadExercises();
    void tickRest();

    cm::Db &db_;
    cm::Settings settings_;
    QString settingsPath_;
    cm::Reminders reminders_;
    bool gameRunning_ = false;
    Overlay exercises_;
    Overlay rest_;
    QTimer restTick_;
    int restLeft_ = 0;
    std::unique_ptr<QWidget> pauseHint_;
    QPointer<QWidget> gamePrompt_;
};
