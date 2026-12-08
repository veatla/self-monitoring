#include "rest_view.h"

#include <QHBoxLayout>
#include <QLabel>
#include <QPushButton>
#include <QVBoxLayout>

RestView::RestView(bool gameRunning, SnoozeBar::Snooze snooze, Media media, QWidget *parent)
    : QWidget(parent) {
    auto *title = new QLabel("Отдых для глаз");
    title->setObjectName("title");
    auto *hint = new QLabel("Посмотри вдаль");
    hint->setObjectName("muted");
    timer_ = new QLabel;
    timer_->setObjectName("timer");

    // The rest pauses the music: these bring it back or switch the track.
    auto *player = new QWidget;
    auto *buttons = new QHBoxLayout(player);
    buttons->setContentsMargins(0, 0, 0, 0);
    const auto addButton = [&](const char *name, const QString &text, win::MediaKey key) {
        auto *button = new QPushButton(text);
        button->setObjectName(name);
        connect(button, &QPushButton::clicked, this, [media, key] { media(key); });
        buttons->addWidget(button);
    };
    addButton("previous", "Назад", win::MediaKey::Previous);
    addButton("playPause", "Пауза / играть", win::MediaKey::PlayPause);
    addButton("next", "Вперёд", win::MediaKey::Next);

    auto *layout = new QVBoxLayout(this);
    for (QWidget *widget : {static_cast<QWidget *>(title), static_cast<QWidget *>(hint),
                            static_cast<QWidget *>(timer_), player,
                            static_cast<QWidget *>(new SnoozeBar(gameRunning, std::move(snooze)))})
        layout->addWidget(widget, 0, Qt::AlignHCenter);
}

void RestView::setSecondsLeft(int seconds) {
    timer_->setNum(seconds);
}
