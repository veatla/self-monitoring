#include "dialogs.h"

#include <QGuiApplication>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QPushButton>
#include <QScreen>
#include <QVBoxLayout>

namespace ui {

QWidget *pauseHint(const QString &key) {
    auto *window = new QWidget;
    window->setObjectName("hint");
    window->setWindowFlags(Qt::Window | Qt::FramelessWindowHint | Qt::WindowStaysOnTopHint
                           | Qt::Tool | Qt::WindowDoesNotAcceptFocus);
    window->setAttribute(Qt::WA_ShowWithoutActivating);
    window->setAttribute(Qt::WA_StyledBackground);
    auto *text = new QLabel(QString("Нажми <b>%1</b>, чтобы поставить игру на паузу. "
                                    "Затем экран закроется на отдых.")
                                .arg(key.toHtmlEscaped()));
    text->setWordWrap(true);
    text->setAlignment(Qt::AlignCenter);
    (new QVBoxLayout(window))->addWidget(text);
    window->resize(460, 90);
    const QRect screen = QGuiApplication::primaryScreen()->geometry();
    window->move(screen.x() + (screen.width() - window->width()) / 2, screen.y() + 40);
    return window;
}

QWidget *gamePrompt(const QString &exe, std::function<void(const GameAnswer &)> answered) {
    auto *window = new QWidget;
    window->setAttribute(Qt::WA_DeleteOnClose);
    window->setWindowFlags(Qt::Window | Qt::WindowStaysOnTopHint);
    window->setWindowTitle("Это игра?");

    auto *question = new QLabel(QString("Добавить <b>%1</b> в список игр?").arg(exe.toHtmlEscaped()));
    question->setWordWrap(true);
    auto *key = new QLineEdit("Esc");
    key->setMaximumWidth(100);
    auto *keyRow = new QHBoxLayout;
    keyRow->addWidget(new QLabel("Клавиша паузы"));
    keyRow->addWidget(key);
    keyRow->addStretch();

    auto *layout = new QVBoxLayout(window);
    layout->setSpacing(12);
    layout->addWidget(question);
    layout->addLayout(keyRow);

    const auto option = [&](const QString &text, std::optional<cm::GameKind> kind) {
        auto *button = new QPushButton(text);
        QObject::connect(button, &QPushButton::clicked, window, [window, key, kind, answered] {
            answered({kind, key->text().trimmed()});
            window->close();
        });
        layout->addWidget(button);
    };
    option("Да, требует концентрации\n(тренировка и отдых покажутся после игры)",
           cm::GameKind::Focus);
    option("Да, но без постоянного внимания\n(отдых показывается как обычно)",
           cm::GameKind::Casual);
    option("Это не игра", std::nullopt);

    window->setMinimumWidth(460);
    return window;
}

} // namespace ui
