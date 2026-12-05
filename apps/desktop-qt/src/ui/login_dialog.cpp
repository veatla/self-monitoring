#include "login_dialog.h"

#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QPointer>
#include <QPushButton>
#include <QVBoxLayout>

namespace ui {

QWidget *loginDialog(const QString &username, LoginSubmit submit) {
    auto *window = new QWidget;
    window->setAttribute(Qt::WA_DeleteOnClose);
    window->setWindowTitle("Вход");

    auto *name = new QLineEdit(username);
    name->setObjectName("username");
    auto *password = new QLineEdit;
    password->setObjectName("password");
    password->setEchoMode(QLineEdit::Password);
    auto *error = new QLabel;
    error->setObjectName("error");
    error->setWordWrap(true);
    error->hide();
    auto *login = new QPushButton("Войти");
    login->setObjectName("login");
    auto *create = new QPushButton("Зарегистрироваться");
    create->setObjectName("register");
    auto *buttons = new QHBoxLayout;
    buttons->addWidget(login);
    buttons->addWidget(create);
    buttons->addStretch();

    auto *layout = new QVBoxLayout(window);
    layout->addWidget(new QLabel("Логин"));
    layout->addWidget(name);
    layout->addWidget(new QLabel("Пароль (от 8 символов)"));
    layout->addWidget(password);
    layout->addWidget(error);
    layout->addLayout(buttons);
    window->setMinimumWidth(360);

    const auto send = [=](bool registerAccount) {
        if (!login->isEnabled())
            return;
        error->hide();
        login->setEnabled(false);
        create->setEnabled(false);
        // The window may be closed before the server answers.
        QPointer<QWidget> alive(window);
        submit({name->text(), password->text(), registerAccount}, [=](const QString &message) {
            if (!alive)
                return;
            if (message.isEmpty()) {
                alive->close();
                return;
            }
            error->setText(message);
            error->show();
            login->setEnabled(true);
            create->setEnabled(true);
        });
    };
    QObject::connect(login, &QPushButton::clicked, window, [send] { send(false); });
    QObject::connect(password, &QLineEdit::returnPressed, window, [send] { send(false); });
    QObject::connect(create, &QPushButton::clicked, window, [send] { send(true); });
    return window;
}

} // namespace ui
