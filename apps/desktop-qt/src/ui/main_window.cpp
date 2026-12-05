#include "main_window.h"

#include "calendar_page.h"
#include "gallery_page.h"
#include "settings_page.h"

#include <QLabel>
#include <QPushButton>
#include <QStackedWidget>
#include <QTabWidget>
#include <QVBoxLayout>

MainWindow::MainWindow(CalendarPage *calendar, GalleryPage *gallery, SettingsPage *settings,
                       std::function<void()> login) {
    setWindowTitle("control-myself");
    resize(900, 700);

    auto *gate = new QWidget;
    auto *text = new QLabel("Упражнения и напоминания работают и без входа, вход нужен для "
                            "приложения и синхронизации.");
    text->setWordWrap(true);
    text->setAlignment(Qt::AlignCenter);
    auto *button = new QPushButton("Войти…");
    connect(button, &QPushButton::clicked, this, [login] { login(); });
    auto *gateLayout = new QVBoxLayout(gate);
    gateLayout->addStretch();
    gateLayout->addWidget(text);
    gateLayout->addWidget(button, 0, Qt::AlignHCenter);
    gateLayout->addStretch();

    auto *tabs = new QTabWidget;
    tabs->addTab(calendar, "Календарь");
    tabs->addTab(gallery, "Галерея");
    tabs->addTab(settings, "Настройки");

    stack_ = new QStackedWidget;
    stack_->addWidget(gate);
    stack_->addWidget(tabs);
    auto *layout = new QVBoxLayout(this);
    layout->addWidget(stack_);
}

void MainWindow::setLoggedIn(bool loggedIn) {
    stack_->setCurrentIndex(loggedIn ? 1 : 0);
}

void MainWindow::open() {
    setWindowState(windowState() & ~Qt::WindowMinimized);
    show();
    raise();
    activateWindow();
}
