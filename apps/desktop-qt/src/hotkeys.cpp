#include "hotkeys.h"

#include "core/keys.h"

#include <QCoreApplication>
#include <QStringList>

#include <windows.h>

Hotkeys::Hotkeys() {
    qApp->installNativeEventFilter(this);
}

Hotkeys::~Hotkeys() {
    clear();
}

void Hotkeys::clear() {
    for (int id = 0; id < static_cast<int>(actions_.size()); ++id)
        UnregisterHotKey(nullptr, id);
    actions_.clear();
}

bool Hotkeys::add(const QString &shortcut, std::function<void()> action) {
    UINT modifiers = MOD_NOREPEAT;
    UINT key = 0;
    for (const QString &part : shortcut.split('+', Qt::SkipEmptyParts)) {
        const QString p = part.trimmed().toUpper();
        if (p == "CTRL")
            modifiers |= MOD_CONTROL;
        else if (p == "ALT")
            modifiers |= MOD_ALT;
        else if (p == "SHIFT")
            modifiers |= MOD_SHIFT;
        else if (p == "WIN")
            modifiers |= MOD_WIN;
        else if (const auto vk = cm::keyToVk(p))
            key = *vk;
        else
            return false;
    }
    if (key == 0 || !RegisterHotKey(nullptr, static_cast<int>(actions_.size()), modifiers, key))
        return false;
    actions_.push_back(std::move(action));
    return true;
}

bool Hotkeys::nativeEventFilter(const QByteArray &, void *message, qintptr *) {
    const MSG *msg = static_cast<MSG *>(message);
    if (msg->message != WM_HOTKEY || msg->wParam >= actions_.size())
        return false;
    actions_[msg->wParam]();
    return true;
}
