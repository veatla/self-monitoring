#pragma once

#include "snooze_bar.h"

class QLabel;

// Content of the eye rest overlay.
class RestView : public QWidget {
public:
    RestView(bool gameRunning, SnoozeBar::Snooze snooze, QWidget *parent = nullptr);
    void setSecondsLeft(int seconds);

private:
    QLabel *timer_;
};
