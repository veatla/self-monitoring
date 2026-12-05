#pragma once

#include <QWidget>

#include <functional>
#include <optional>

// "Напомнить через N минут", or "Напомнить потом" while a game is running.
class SnoozeBar : public QWidget {
public:
    // No value means "after the game is closed".
    using Snooze = std::function<void(std::optional<int>)>;

    SnoozeBar(bool gameRunning, Snooze snooze, QWidget *parent = nullptr);
};
