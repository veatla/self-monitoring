#pragma once

#include <QList>
#include <QObject>
#include <QWidget>

#include <functional>

// One fullscreen window. It refuses to close; only Overlay destroys it.
class OverlayWindow : public QWidget {
public:
    OverlayWindow(QScreen *screen, QWidget *content);
    QWidget *content() const { return content_; }

protected:
    void closeEvent(QCloseEvent *event) override;
    void keyPressEvent(QKeyEvent *event) override;

private:
    QWidget *content_;
};

// A locking window on every monitor, each with its own copy of the content.
class Overlay : public QObject {
public:
    using Factory = std::function<QWidget *()>;

    explicit Overlay(Factory factory, QObject *parent = nullptr);
    ~Overlay() override;

    bool isActive() const { return active_; }
    void open();
    // Safe to call from a button inside the overlay.
    void close();
    QList<QWidget *> contents() const;

private:
    void createWindows();
    void destroyWindows();

    Factory factory_;
    bool active_ = false;
    QList<OverlayWindow *> windows_;
};
