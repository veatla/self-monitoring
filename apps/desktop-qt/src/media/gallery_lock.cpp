#include "gallery_lock.h"

#include <QCryptographicHash>
#include <QDateTime>
#include <QFile>
#include <QJsonDocument>
#include <QJsonObject>
#include <QPasswordDigestor>
#include <QRandomGenerator>
#include <QSaveFile>

namespace cm::media {

namespace {

constexpr int kFreeTries = 5;
constexpr qint64 kPenaltyMs = 30000;
constexpr int kIterations = 100000;

QJsonObject read(const QString &path) {
    QFile file(path);
    if (!file.open(QIODevice::ReadOnly))
        return {};
    return QJsonDocument::fromJson(file.readAll()).object();
}

bool write(const QString &path, const QJsonObject &json) {
    QSaveFile file(path);
    if (!file.open(QIODevice::WriteOnly))
        return false;
    file.write(QJsonDocument(json).toJson());
    return file.commit();
}

QByteArray hash(const QString &pin, const QByteArray &salt) {
    return QPasswordDigestor::deriveKeyPbkdf2(QCryptographicHash::Sha256, pin.toUtf8(), salt,
                                              kIterations, 32);
}

} // namespace

GalleryLock::GalleryLock(QString path, std::function<qint64()> now)
    : path_(std::move(path)), now_(now ? std::move(now) : QDateTime::currentMSecsSinceEpoch) {}

bool GalleryLock::hasPin() const {
    return read(path_).contains("hash");
}

bool GalleryLock::setPin(const QString &pin) {
    QByteArray salt(16, Qt::Uninitialized);
    for (char &byte : salt)
        byte = static_cast<char>(QRandomGenerator::system()->generate());
    return write(path_, {{"salt", QString::fromLatin1(salt.toBase64())},
                         {"hash", QString::fromLatin1(hash(pin, salt).toBase64())}});
}

GalleryLock::Result GalleryLock::check(const QString &pin) {
    if (waitSecs() > 0)
        return Result::Wait;
    QJsonObject json = read(path_);
    const QByteArray salt = QByteArray::fromBase64(json["salt"].toString().toLatin1());
    const QByteArray stored = QByteArray::fromBase64(json["hash"].toString().toLatin1());
    if (stored.isEmpty())
        return Result::Wrong;
    if (hash(pin, salt) == stored) {
        json.remove("failures");
        json.remove("blocked_until");
        write(path_, json);
        return Result::Ok;
    }
    const int failures = json["failures"].toInt() + 1;
    json["failures"] = failures;
    if (failures >= kFreeTries)
        json["blocked_until"] = now_() + kPenaltyMs;
    write(path_, json);
    return failures >= kFreeTries ? Result::Wait : Result::Wrong;
}

int GalleryLock::waitSecs() const {
    const qint64 wait = read(path_)["blocked_until"].toInteger() - now_();
    // The upper bound frees a user whose clock was moved back.
    return wait > 0 && wait <= kPenaltyMs ? static_cast<int>((wait + 999) / 1000) : 0;
}

void GalleryLock::clear() {
    QFile::remove(path_);
}

} // namespace cm::media
