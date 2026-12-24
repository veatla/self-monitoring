#pragma once

#include "core/days.h"
#include "core/scheduler.h"
#include "media/media_api.h"
#include "media/uploader.h"
#include "overlay.h"
#include "sync/realtime.h"
#include "sync/sync_client.h"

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
    cm::media::Api &mediaApi() { return mediaApi_; }
    cm::media::Uploader &uploader() { return uploader_; }
    cm::Reminders &reminders() { return reminders_; }
    bool gameRunning() const { return gameRunning_; }
    void setGameRunning(bool running) { gameRunning_ = running; }
    bool overlayBusy() const { return exercises_.isActive() || rest_.isActive(); }

    // Notifications for the tray and the main window.
    std::function<void(bool)> eyesBreakChanged;
    std::function<void(const cm::Game &)> gameAdded;
    std::function<void()> daysChanged;
    std::function<void()> accountChanged;
    std::function<void()> mediaChanged;
    std::function<void(const QString &version)> releaseAnnounced;
    // Registers the hotkeys from settings; returns the ones that were refused.
    std::function<QStringList()> applyHotkeys;

    // From the settings screen. Account fields and ignored apps are left as they are.
    // Returns an error to show; the settings are saved either way.
    QString saveSettings(cm::Settings edited);
    // After the user edited a day.
    void onDayEdited();
    void setEyesBreak(bool enabled);
    void addGame(const cm::Game &game);
    void ignoreExe(const QString &exe);

    // Starts syncing and listening for changes on the server.
    void startSync();
    void syncNow(cm::sync::Client::Done done);
    bool loggedIn() const { return !settings_.syncToken.isEmpty(); }
    void showLogin();
    void logout();

    // Queues the exercises if they are due; the watcher shows them when nothing blocks.
    // Syncs first: the day may already be done on the phone.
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
    bool exercisesDue() const;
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
    cm::sync::Client sync_;
    cm::sync::Realtime realtime_;
    cm::media::Api mediaApi_;
    cm::media::Uploader uploader_;
    std::unique_ptr<QWidget> pauseHint_;
    QPointer<QWidget> login_;
    QPointer<QWidget> gamePrompt_;
};
