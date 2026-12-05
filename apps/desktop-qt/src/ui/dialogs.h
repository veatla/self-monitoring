#pragma once

#include "core/settings.h"

#include <QWidget>

#include <functional>
#include <optional>

namespace ui {

// Small non-focusable banner asking to press the game's pause key. The caller owns it.
QWidget *pauseHint(const QString &key);

struct GameAnswer {
    // No value means "this is not a game".
    std::optional<cm::GameKind> kind;
    QString pauseKey;
};

// Asks whether a just closed fullscreen process is a game. Deletes itself when closed.
QWidget *gamePrompt(const QString &exe, std::function<void(const GameAnswer &)> answered);

} // namespace ui
