#pragma once

#include <QWidget>

#include <functional>

class CalendarPage;
class SettingsPage;
class QStackedWidget;

// The window opened from the tray. It needs an account; exercises and rest do not.
class MainWindow : public QWidget {
public:
    MainWindow(CalendarPage *calendar, SettingsPage *settings, std::function<void()> login);

    void setLoggedIn(bool loggedIn);
    void open();

private:
    QStackedWidget *stack_;
};
