#include "keyhook.h"

#include <QCoreApplication>
#include <QTimer>

#include <windows.h>

namespace win::keyhook {
namespace {

HHOOK hook = nullptr;
unsigned wanted = 0;
std::function<void()> callback;

LRESULT CALLBACK hookProc(int code, WPARAM wparam, LPARAM lparam) {
    if (code >= 0 && wanted != 0 && (wparam == WM_KEYDOWN || wparam == WM_SYSKEYDOWN)
        && reinterpret_cast<KBDLLHOOKSTRUCT *>(lparam)->vkCode == wanted) {
        wanted = 0;
        // Leave the hook quickly: the key still has to reach the game.
        QTimer::singleShot(0, qApp, [] {
            auto pressed = std::move(callback);
            cancel();
            if (pressed)
                pressed();
        });
    }
    return CallNextHookEx(nullptr, code, wparam, lparam);
}

} // namespace

void waitForKey(unsigned vk, std::function<void()> pressed) {
    cancel();
    wanted = vk;
    callback = std::move(pressed);
    hook = SetWindowsHookExW(WH_KEYBOARD_LL, hookProc, GetModuleHandleW(nullptr), 0);
    if (!hook) {
        qWarning("keyboard hook failed: %lu", GetLastError());
        // Without the hook the rest would never appear.
        auto now = std::move(callback);
        cancel();
        now();
    }
}

void cancel() {
    wanted = 0;
    callback = nullptr;
    if (hook) {
        UnhookWindowsHookEx(hook);
        hook = nullptr;
    }
}

} // namespace win::keyhook
