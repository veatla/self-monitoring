#pragma once

#include <QAbstractNativeEventFilter>
#include <QString>

#include <functional>
#include <vector>

// System-wide hotkeys through RegisterHotKey.
class Hotkeys : public QAbstractNativeEventFilter {
public:
    Hotkeys();
    ~Hotkeys() override;

    // `shortcut` looks like "Ctrl+Alt+E". False if it is invalid or already taken.
    bool add(const QString &shortcut, std::function<void()> action);
    void clear();

    bool nativeEventFilter(const QByteArray &eventType, void *message, qintptr *result) override;

private:
    // The hotkey id is the index in this list.
    std::vector<std::function<void()>> actions_;
};
