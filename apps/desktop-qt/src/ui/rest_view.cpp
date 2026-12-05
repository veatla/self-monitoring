#include "rest_view.h"

#include <QLabel>
#include <QVBoxLayout>

RestView::RestView(bool gameRunning, SnoozeBar::Snooze snooze, QWidget *parent) : QWidget(parent) {
    auto *title = new QLabel("Отдых для глаз");
    title->setObjectName("title");
    auto *hint = new QLabel("Посмотри вдаль");
    hint->setObjectName("muted");
    timer_ = new QLabel;
    timer_->setObjectName("timer");

    auto *layout = new QVBoxLayout(this);
    for (QWidget *widget : {static_cast<QWidget *>(title), static_cast<QWidget *>(hint),
                            static_cast<QWidget *>(timer_),
                            static_cast<QWidget *>(new SnoozeBar(gameRunning, std::move(snooze)))})
        layout->addWidget(widget, 0, Qt::AlignHCenter);
}

void RestView::setSecondsLeft(int seconds) {
    timer_->setNum(seconds);
}
