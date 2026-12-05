#include "overlay.h"

#include <QCloseEvent>
#include <QGuiApplication>
#include <QScreen>
#include <QVBoxLayout>

OverlayWindow::OverlayWindow(QScreen *screen, QWidget *content) : content_(content) {
    setWindowFlags(Qt::Window | Qt::FramelessWindowHint | Qt::WindowStaysOnTopHint | Qt::Tool);
    setObjectName("overlay");

    auto *layout = new QVBoxLayout(this);
    layout->addStretch();
    layout->addWidget(content, 0, Qt::AlignHCenter);
    layout->addStretch();

    setScreen(screen);
    setGeometry(screen->geometry());
}

void OverlayWindow::closeEvent(QCloseEvent *event) {
    event->ignore();
}

void OverlayWindow::keyPressEvent(QKeyEvent *event) {
    event->accept();
}

Overlay::Overlay(Factory factory, QObject *parent) : QObject(parent), factory_(std::move(factory)) {
    // Monitors plugged in or out while locked: cover the new set.
    auto reopen = [this] {
        if (active_)
            createWindows();
    };
    connect(qApp, &QGuiApplication::screenAdded, this, reopen);
    connect(qApp, &QGuiApplication::screenRemoved, this, reopen, Qt::QueuedConnection);
}

Overlay::~Overlay() {
    qDeleteAll(windows_);
}

void Overlay::open() {
    if (active_)
        return;
    active_ = true;
    createWindows();
}

void Overlay::close() {
    active_ = false;
    destroyWindows();
}

QList<QWidget *> Overlay::contents() const {
    QList<QWidget *> result;
    for (const OverlayWindow *window : windows_)
        result << window->content();
    return result;
}

void Overlay::createWindows() {
    destroyWindows();
    for (QScreen *screen : QGuiApplication::screens()) {
        auto *window = new OverlayWindow(screen, factory_());
        window->showFullScreen();
        windows_ << window;
    }
    if (!windows_.isEmpty()) {
        windows_.first()->raise();
        windows_.first()->activateWindow();
    }
}

void Overlay::destroyWindows() {
    for (OverlayWindow *window : std::as_const(windows_)) {
        window->hide();
        window->deleteLater();
    }
    windows_.clear();
}
