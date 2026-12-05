#pragma once

#include <QWidget>

#include <functional>

namespace win {

// A never shown window that reports Windows logon and unlock.
class SessionWatcher : public QWidget {
public:
    explicit SessionWatcher(std::function<void()> unlocked);
    ~SessionWatcher() override;

protected:
    bool nativeEvent(const QByteArray &eventType, void *message, qintptr *result) override;

private:
    std::function<void()> unlocked_;
};

} // namespace win
