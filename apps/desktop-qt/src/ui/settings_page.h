#pragma once

#include "core/settings.h"

#include <QWidget>

#include <functional>

class QCheckBox;
class QLabel;
class QLineEdit;
class QSpinBox;
class QTimeEdit;
class QVBoxLayout;

class SettingsPage : public QWidget {
public:
    struct Events {
        // Returns an error to show, empty on success.
        std::function<QString(const cm::Settings &, bool autostart)> save;
        std::function<void()> previewRest;
        std::function<void(std::function<void(const QString &)>)> syncNow;
        std::function<void()> logout;
    };

    explicit SettingsPage(Events events, QWidget *parent = nullptr);

    // Fills the form, dropping unsaved edits.
    void load(const cm::Settings &settings, bool autostart);
    // Changes made elsewhere (tray, hotkey, game prompt) while the form is open.
    void setEyesBreak(bool enabled);
    void putGame(const cm::Game &game);

    // The form as it is now, on top of the loaded settings.
    cm::Settings edited() const;

private:
    void addTaskRow(const cm::Task &task);
    void addGameRow(const cm::Game &game);
    void addGameByName();
    void save();

    Events events_;
    cm::Settings base_;

    QVBoxLayout *tasks_;
    QVBoxLayout *games_;
    QSpinBox *stepsGoal_;
    QTimeEdit *exerciseTime_;
    QCheckBox *eyesBreak_;
    QSpinBox *interval_;
    QSpinBox *duration_;
    QSpinBox *grace_;
    QLineEdit *newGame_;
    QLabel *gameError_;
    QLineEdit *toggleHotkey_;
    QLineEdit *emergencyHotkey_;
    QCheckBox *autostart_;
    QLineEdit *excludedUsers_;
    QLabel *status_;
    QLabel *account_;
    QLabel *syncStatus_;
};
