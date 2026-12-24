#pragma once

#include <QNetworkAccessManager>
#include <QUrl>
#include <QVersionNumber>

#include <functional>
#include <optional>

namespace cm::update {

struct Release {
    QVersionNumber version;
    QUrl url;
    QByteArray sha256; // hex
};

// Reads GitHub's "latest release" answer. Empty unless it is newer than `current` and
// has a file ending in `suffix` with a SHA-256 digest.
std::optional<Release> newerRelease(const QByteArray &json, const QVersionNumber &current,
                                    const QString &suffix);

// Looks for a newer release and downloads its installer.
class Updater : public QObject {
public:
    Updater(QUrl latestRelease, QVersionNumber current, QString downloadDir);

    // Called with the path of a downloaded and verified installer.
    std::function<void(const QString &path)> ready;
    // Nothing to install (empty error) or the check failed.
    std::function<void(const QString &error)> finished;

    void check();
    // The server says `version` is out: checks if it is newer than what we have.
    void announced(const QString &version);

private:
    void download(const Release &release);
    void finish(const QString &error);

    QUrl latestRelease_;
    QVersionNumber current_;
    QString downloadDir_;
    QVersionNumber downloaded_;
    bool busy_ = false;
    QNetworkAccessManager network_;
};

} // namespace cm::update
