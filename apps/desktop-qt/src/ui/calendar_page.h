#pragma once

#include "core/days.h"

#include <QHash>
#include <QWidget>

#include <functional>

class DayCalendar;
class LineChart;
class QLabel;
class QLineEdit;
class QPlainTextEdit;
class QProgressBar;

// The month grid colored by day status, the selected day and the weight chart.
class CalendarPage : public QWidget {
public:
    // `changed` is called after the user edited a day here.
    CalendarPage(cm::Db &db, const cm::Settings &settings, std::function<void()> changed,
                 QWidget *parent = nullptr);

    // Re-reads the data, keeping whatever is being typed.
    void reload();
    void select(const QDate &date);

private:
    void load();
    void showSelected(bool keepEdits);
    void saveNotes();
    void mark(const QString &status);

    cm::Db &db_;
    const cm::Settings &settings_;
    std::function<void()> changed_;
    QHash<QString, cm::DayRecord> records_;
    // What the inputs were last filled with, to tell edits from stored values.
    QString shownWeight_;
    QString shownComment_;

    DayCalendar *calendar_;
    QLabel *title_;
    QLabel *status_;
    QLabel *stepsText_;
    QProgressBar *steps_;
    QLabel *health_;
    QLabel *tasks_;
    QLineEdit *weight_;
    QPlainTextEdit *comment_;
    QLabel *message_;
    LineChart *chart_;
};
