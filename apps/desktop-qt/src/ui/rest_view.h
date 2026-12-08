#pragma once

#include "snooze_bar.h"
#include "win/media_pause.h"

class QLabel;

// Content of the eye rest overlay.
class RestView : public QWidget {
public:
    using Media = std::function<void(win::MediaKey)>;

    RestView(bool gameRunning, SnoozeBar::Snooze snooze, Media media, QWidget *parent = nullptr);
    void setSecondsLeft(int seconds);

private:
    QLabel *timer_;
};
