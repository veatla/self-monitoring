#include "thumbs.h"

#include <QNetworkDiskCache>
#include <QNetworkReply>

namespace ui {

Thumbs::Thumbs(const QString &cacheDir) {
    if (!cacheDir.isEmpty()) {
        auto *disk = new QNetworkDiskCache(&network_);
        disk->setCacheDirectory(cacheDir);
        disk->setMaximumCacheSize(200 * 1024 * 1024);
        network_.setCache(disk);
    }
}

QPixmap Thumbs::get(const QString &url) {
    if (const QPixmap *cached = memory_.object(url))
        return *cached;
    if (url.isEmpty() || pending_.contains(url) || failed_.contains(url))
        return {};
    pending_.insert(url);
    QNetworkRequest request{QUrl::fromEncoded(url.toUtf8())};
    request.setAttribute(QNetworkRequest::CacheLoadControlAttribute, QNetworkRequest::PreferCache);
    request.setTransferTimeout(30'000);
    QNetworkReply *reply = network_.get(request);
    connect(reply, &QNetworkReply::finished, this, [this, reply, url] {
        reply->deleteLater();
        pending_.remove(url);
        QPixmap pixmap;
        if (reply->error() != QNetworkReply::NoError || !pixmap.loadFromData(reply->readAll())) {
            // The preview may not exist yet: ask again after the next refresh.
            failed_.insert(url);
            return;
        }
        memory_.insert(url, new QPixmap(pixmap));
        if (loaded)
            loaded();
    });
    return {};
}

void Thumbs::clear() {
    memory_.clear();
    failed_.clear();
}

} // namespace ui
