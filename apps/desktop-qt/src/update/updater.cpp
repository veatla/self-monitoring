#include "updater.h"

#include <QCryptographicHash>
#include <QDir>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QNetworkReply>
#include <QSaveFile>

#include <memory>

namespace cm::update {

namespace {

// Aborts a request that stops receiving data.
constexpr int kStallMs = 30000;

QNetworkRequest request(const QUrl &url) {
    QNetworkRequest result(url);
    // GitHub refuses requests without a User-Agent.
    result.setHeader(QNetworkRequest::UserAgentHeader, "control-myself");
    result.setTransferTimeout(kStallMs);
    return result;
}

} // namespace

std::optional<Release> newerRelease(const QByteArray &json, const QVersionNumber &current,
                                    const QString &suffix) {
    const QJsonObject release = QJsonDocument::fromJson(json).object();
    QString tag = release["tag_name"].toString();
    if (tag.startsWith('v'))
        tag.remove(0, 1);
    const QVersionNumber version = QVersionNumber::fromString(tag).normalized();
    if (version.isNull() || version <= current.normalized())
        return std::nullopt;

    const QJsonArray assets = release["assets"].toArray();
    for (const QJsonValue &value : assets) {
        const QJsonObject asset = value.toObject();
        const QString digest = asset["digest"].toString();
        if (!asset["name"].toString().endsWith(suffix) || !digest.startsWith("sha256:"))
            continue;
        return Release{version, QUrl(asset["browser_download_url"].toString()),
                       digest.mid(7).toLatin1().toLower()};
    }
    return std::nullopt;
}

Updater::Updater(QUrl latestRelease, QVersionNumber current, QString downloadDir)
    : latestRelease_(std::move(latestRelease)), current_(std::move(current)),
      downloadDir_(std::move(downloadDir)) {}

void Updater::announced(const QString &version) {
    const QVersionNumber number = QVersionNumber::fromString(version).normalized();
    if (number > current_.normalized() && number > downloaded_)
        check();
}

void Updater::check() {
    if (busy_)
        return;
    busy_ = true;
    QNetworkReply *reply = network_.get(request(latestRelease_));
    connect(reply, &QNetworkReply::finished, this, [this, reply] {
        reply->deleteLater();
        if (reply->error() != QNetworkReply::NoError)
            return finish(reply->errorString());
        const auto release = newerRelease(reply->readAll(), current_, ".exe");
        if (!release)
            return finish({});
        download(*release);
    });
}

void Updater::download(const Release &release) {
    if (!QDir().mkpath(downloadDir_))
        return finish("не удалось создать " + downloadDir_);

    const QString path = downloadDir_ + "/control-myself-setup.exe";
    auto file = std::make_shared<QSaveFile>(path);
    if (!file->open(QIODevice::WriteOnly))
        return finish(file->errorString());
    auto hash = std::make_shared<QCryptographicHash>(QCryptographicHash::Sha256);

    QNetworkReply *reply = network_.get(request(release.url));
    const auto store = [reply, file, hash] {
        const QByteArray chunk = reply->readAll();
        hash->addData(chunk);
        file->write(chunk);
    };
    connect(reply, &QNetworkReply::readyRead, this, store);
    connect(reply, &QNetworkReply::finished, this,
            [this, reply, store, file, hash, path, expected = release.sha256,
             version = release.version] {
                reply->deleteLater();
                if (reply->error() != QNetworkReply::NoError)
                    return finish(reply->errorString());
                store();
                if (hash->result().toHex() != expected)
                    return finish("контрольная сумма не совпала");
                if (!file->commit())
                    return finish(file->errorString());
                busy_ = false;
                downloaded_ = version;
                if (ready)
                    ready(path);
            });
}

void Updater::finish(const QString &error) {
    busy_ = false;
    if (finished)
        finished(error);
}

} // namespace cm::update
