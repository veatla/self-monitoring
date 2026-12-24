#pragma once

#include <QString>

#include <functional>

namespace cm::media {

constexpr int kPinLength = 4;

// The PIN of the gallery. Only a salted hash is stored, in its own file.
class GalleryLock {
public:
    enum class Result { Ok, Wrong, Wait };

    // `now` is in ms since the epoch; tests replace it.
    explicit GalleryLock(QString path, std::function<qint64()> now = {});

    bool hasPin() const;
    // False when the file cannot be written.
    bool setPin(const QString &pin);
    // After too many wrong PINs in a row every further try has to wait.
    Result check(const QString &pin);
    // Seconds left to wait, 0 if a try is allowed.
    int waitSecs() const;
    // Forgets the PIN; used on logout.
    void clear();

private:
    QString path_;
    std::function<qint64()> now_;
};

} // namespace cm::media
