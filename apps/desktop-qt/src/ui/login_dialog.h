#pragma once

#include <QString>
#include <QWidget>

#include <functional>

namespace ui {

struct Credentials {
    QString username;
    QString password;
    bool registerAccount = false;
};

// `submit` must call `done` once with an error, or with an empty string on success.
using LoginSubmit = std::function<void(const Credentials &, std::function<void(const QString &)> done)>;

// Login and registration window. Deletes itself when closed.
QWidget *loginDialog(const QString &username, LoginSubmit submit);

} // namespace ui
