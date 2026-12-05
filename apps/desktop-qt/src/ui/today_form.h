#pragma once

#include "core/days.h"

#include <QWidget>

#include <functional>

class QLabel;
class QLineEdit;
class QPlainTextEdit;
class QPushButton;
class QSpinBox;
class QVBoxLayout;

// Today's exercises with weight, comment, "Готово" and "Пропустить".
class TodayForm : public QWidget {
public:
    struct Events {
        std::function<void()> changed;  // the task list was edited
        std::function<void()> finished; // the day got its status
    };

    TodayForm(cm::Db &db, const cm::Settings &settings, Events events, QWidget *parent = nullptr);

    // Re-reads the day, keeping whatever is being typed.
    void reload();

private:
    void showDay(const cm::DayRecord &day);
    void addExtra();
    void submit(const QString &status);
    void notifyChanged();

    cm::Db &db_;
    const cm::Settings &settings_;
    Events events_;
    // What the inputs were last filled with, to tell edits from stored values.
    QString shownWeight_;
    QString shownComment_;

    QLabel *summary_;
    QVBoxLayout *tasks_;
    QLineEdit *extraTitle_;
    QSpinBox *extraCount_;
    QLineEdit *weight_;
    QPlainTextEdit *comment_;
    QLabel *error_;
    QPushButton *done_;
};
