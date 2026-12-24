#include "controller.h"

#include "core/keys.h"
#include "ui/dialogs.h"
#include "ui/login_dialog.h"
#include "ui/rest_view.h"
#include "ui/today_form.h"
#include "win/keyhook.h"
#include "win/media_pause.h"

#include <QLabel>
#include <QVBoxLayout>

Controller::Controller(cm::Db &db, cm::Settings settings, QString settingsPath)
    : db_(db), settings_(std::move(settings)), settingsPath_(std::move(settingsPath)),
      exercises_([this] { return createExercises(); }), rest_([this] { return createRest(); }),
      sync_(db_, settings_.serverUrl, [this] { return settings_.syncToken; }),
      realtime_(settings_.serverUrl, [this] { return settings_.syncToken; }),
      mediaApi_(settings_.serverUrl, [this] { return settings_.syncToken; }),
      uploader_(mediaApi_) {
    sync_.pulled = [this] { reloadExercises(); };
    realtime_.connected = [this] {
        sync_.sync();
        // Files may have been added or deleted while the link was down.
        if (mediaChanged)
            mediaChanged();
    };
    realtime_.event = [this](const QString &kind) {
        if (kind == "days" || kind == "all")
            sync_.sync();
        if ((kind == "media" || kind == "all") && mediaChanged)
            mediaChanged();
        if (kind.startsWith("release:") && releaseAnnounced)
            releaseAnnounced(kind.mid(8));
    };
    restTick_.setInterval(1000);
    connect(&restTick_, &QTimer::timeout, this, [this] { tickRest(); });
}

Controller::~Controller() {
    win::keyhook::cancel();
    delete gamePrompt_;
    delete login_;
}

void Controller::startSync() {
    sync_.startPeriodic();
    realtime_.start();
}

void Controller::syncNow(cm::sync::Client::Done done) {
    sync_.sync(std::move(done));
}

void Controller::showLogin() {
    if (!login_) {
        login_ = ui::loginDialog(
            settings_.syncUsername,
            [this](const ui::Credentials &c, std::function<void(const QString &)> done) {
                sync_.authenticate(c.username, c.password, c.registerAccount,
                                   [this, name = c.username.trimmed(),
                                    done](const QString &token, const QString &error) {
                                       if (error.isEmpty()) {
                                           uploader_.cancelAll();
                                           settings_.syncUsername = name;
                                           settings_.syncToken = token;
                                           save();
                                           sync_.resetCursor();
                                           sync_.sync();
                                           if (accountChanged)
                                               accountChanged();
                                       }
                                       done(error);
                                   });
            });
    }
    login_->show();
    login_->raise();
    login_->activateWindow();
}

void Controller::logout() {
    sync_.revoke(settings_.syncToken);
    settings_.syncToken.clear();
    save();
    uploader_.cancelAll();
    if (accountChanged)
        accountChanged();
}

void Controller::save() {
    if (!settings_.save(settingsPath_))
        qWarning("cannot save %s", qUtf8Printable(settingsPath_));
}

void Controller::setEyesBreak(bool enabled) {
    if (settings_.eyesBreakEnabled == enabled)
        return;
    settings_.eyesBreakEnabled = enabled;
    save();
    if (eyesBreakChanged)
        eyesBreakChanged(enabled);
}

void Controller::addGame(const cm::Game &game) {
    settings_.games.removeIf([&](const cm::Game &g) {
        return g.exe.compare(game.exe, Qt::CaseInsensitive) == 0;
    });
    settings_.games.append(game);
    save();
    if (gameAdded)
        gameAdded(game);
}

QString Controller::saveSettings(cm::Settings edited) {
    edited.serverUrl = settings_.serverUrl;
    edited.syncUsername = settings_.syncUsername;
    edited.syncToken = settings_.syncToken;
    edited.ignoredExes = settings_.ignoredExes;
    const bool eyesChanged = edited.eyesBreakEnabled != settings_.eyesBreakEnabled;
    settings_ = std::move(edited);
    const bool saved = settings_.save(settingsPath_);
    if (eyesChanged && eyesBreakChanged)
        eyesBreakChanged(settings_.eyesBreakEnabled);
    const QStringList refused = applyHotkeys ? applyHotkeys() : QStringList();
    reloadExercises();
    if (!saved)
        return "Не удалось записать файл настроек";
    if (!refused.isEmpty())
        return "Сохранено, но хоткей не принят: " + refused.join(", ");
    return {};
}

void Controller::ignoreExe(const QString &exe) {
    if (settings_.ignoredExes.contains(exe, Qt::CaseInsensitive))
        return;
    settings_.ignoredExes << exe;
    save();
}

bool Controller::exercisesDue() const {
    return !settings_.isUserExcluded(qEnvironmentVariable("USERNAME"))
        && settings_.exerciseTimeReached(QTime::currentTime()) && cm::days::isDayOpen(db_);
}

void Controller::requestExercisesIfDue() {
    if (!exercisesDue())
        return;
    sync_.refresh(6000, [this] {
        if (exercisesDue())
            reminders_.request(cm::Kind::Exercises);
    });
}

void Controller::showExercises() {
    exercises_.open();
}

void Controller::showRest() {
    closePauseHint();
    if (exercises_.isActive() || rest_.isActive())
        return;
    win::pauseMedia();
    restLeft_ = settings_.breakDurationSec;
    rest_.open();
    restTick_.start();
}

void Controller::showRestAfterKey(const QString &key) {
    const auto vk = cm::keyToVk(key);
    if (!vk) {
        showRest();
        return;
    }
    pauseHint_.reset(ui::pauseHint(key));
    pauseHint_->show();
    win::keyhook::waitForKey(*vk, [this] { showRest(); });
}

void Controller::showGamePrompt(const QString &exe) {
    delete gamePrompt_;
    gamePrompt_ = ui::gamePrompt(exe, [this, exe](const ui::GameAnswer &answer) {
        if (answer.kind)
            addGame({exe, *answer.kind, answer.pauseKey});
        else
            ignoreExe(exe);
    });
    gamePrompt_->show();
    gamePrompt_->activateWindow();
}

void Controller::emergencyClose() {
    win::keyhook::cancel();
    closePauseHint();
    finishExercises();
    finishRest();
}

void Controller::finishExercises() {
    exercises_.close();
}

void Controller::onDayEdited() {
    reloadExercises();
    sync_.sync();
}

void Controller::finishRest() {
    restTick_.stop();
    rest_.close();
}

void Controller::closePauseHint() {
    pauseHint_.reset();
}

void Controller::snooze(cm::Kind kind, std::optional<int> minutes) {
    reminders_.snooze(kind, minutes, cm::nowMs());
    if (kind == cm::Kind::Exercises)
        finishExercises();
    else
        finishRest();
}

QWidget *Controller::createExercises() {
    auto *page = new QWidget;
    auto *title = new QLabel("Время размяться");
    title->setObjectName("title");

    // Each monitor has its own form: show the edits of one on the others.
    auto *form = new TodayForm(db_, settings_,
                               {.changed = [this] { onDayEdited(); },
                                .finished =
                                    [this] {
                                        finishExercises();
                                        onDayEdited();
                                    }});

    auto *layout = new QVBoxLayout(page);
    layout->setSpacing(16);
    layout->addWidget(title, 0, Qt::AlignHCenter);
    layout->addWidget(form);
    layout->addWidget(new SnoozeBar(
        gameRunning_, [this](std::optional<int> m) { snooze(cm::Kind::Exercises, m); }));
    return page;
}

void Controller::reloadExercises() {
    for (QWidget *page : exercises_.contents())
        if (auto *form = static_cast<TodayForm *>(page->findChild<QWidget *>("today")))
            form->reload();
    if (daysChanged)
        daysChanged();
}

QWidget *Controller::createRest() {
    auto *view = new RestView(
        gameRunning_, [this](std::optional<int> m) { snooze(cm::Kind::Rest, m); },
        win::pressMediaKey);
    view->setSecondsLeft(restLeft_);
    return view;
}

void Controller::tickRest() {
    if (--restLeft_ <= 0) {
        finishRest();
        return;
    }
    for (QWidget *view : rest_.contents())
        static_cast<RestView *>(view)->setSecondsLeft(restLeft_);
}
