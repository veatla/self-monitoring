#pragma once

#include <QWidget>

#include <functional>

class CalendarPage;
class GalleryGate;
class SettingsPage;
class QStackedWidget;

// The window opened from the tray. It needs an account; exercises and rest do not.
class MainWindow : public QWidget {
public:
    MainWindow(CalendarPage *calendar, GalleryGate *gallery, SettingsPage *settings,
               std::function<void()> login);

    void setLoggedIn(bool loggedIn);
    void open();

protected:
    // Hidden to the tray: the gallery asks for the PIN again.
    void hideEvent(QHideEvent *event) override;

private:
    GalleryGate *gallery_;
    QStackedWidget *stack_;
};
