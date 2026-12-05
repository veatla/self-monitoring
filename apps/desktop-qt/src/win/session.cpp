#include "session.h"

#include <windows.h>
#include <wtsapi32.h>

namespace win {

SessionWatcher::SessionWatcher(std::function<void()> unlocked) : unlocked_(std::move(unlocked)) {
    if (!WTSRegisterSessionNotification(reinterpret_cast<HWND>(winId()), NOTIFY_FOR_THIS_SESSION))
        qWarning("session notifications unavailable: %lu", GetLastError());
}

SessionWatcher::~SessionWatcher() {
    WTSUnRegisterSessionNotification(reinterpret_cast<HWND>(winId()));
}

bool SessionWatcher::nativeEvent(const QByteArray &, void *message, qintptr *) {
    const MSG *msg = static_cast<MSG *>(message);
    if (msg->message == WM_WTSSESSION_CHANGE
        && (msg->wParam == WTS_SESSION_LOGON || msg->wParam == WTS_SESSION_UNLOCK))
        unlocked_();
    return false;
}

} // namespace win
