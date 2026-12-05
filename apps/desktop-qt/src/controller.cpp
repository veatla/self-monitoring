#include "controller.h"

#include "core/keys.h"
#include "ui/dialogs.h"
#include "ui/rest_view.h"
#include "ui/today_form.h"
#include "win/keyhook.h"
#include "win/media_pause.h"

#include <QLabel>
#include <QVBoxLayout>

Controller::Controller(cm::Db &db, cm::Settings settings, QString settingsPath)
    : db_(db), settings_(std::move(settings)), settingsPath_(std::move(settingsPath)),
      exercises_([this] { return createExercises(); }), rest_([this] { return createRest(); }) {
    restTick_.setInterval(1000);
    connect(&restTick_, &QTimer::timeout, this, [this] { tickRest(); });
}

Controller::~Controller() {
    win::keyhook::cancel();
    delete gamePrompt_;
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
}

void Controller::ignoreExe(const QString &exe) {
    if (settings_.ignoredExes.contains(exe, Qt::CaseInsensitive))
        return;
    settings_.ignoredExes << exe;
    save();
}

void Controller::requestExercisesIfDue() {
    if (settings_.isUserExcluded(qEnvironmentVariable("USERNAME"))
        || !settings_.exerciseTimeReached(QTime::currentTime()) || !cm::days::isDayOpen(db_))
        return;
    reminders_.request(cm::Kind::Exercises);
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
                               {.changed = [this] { reloadExercises(); },
                                .finished = [this] { finishExercises(); }});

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
}

QWidget *Controller::createRest() {
    auto *view = new RestView(gameRunning_,
                              [this](std::optional<int> m) { snooze(cm::Kind::Rest, m); });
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
