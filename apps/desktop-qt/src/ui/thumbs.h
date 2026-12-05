#pragma once

#include <QCache>
#include <QNetworkAccessManager>
#include <QObject>
#include <QPixmap>
#include <QSet>

#include <functional>

namespace ui {

// Gallery previews. Their URLs never change, so each one is downloaded once and
// kept on disk; originals are never stored.
class Thumbs : public QObject {
public:
    explicit Thumbs(const QString &cacheDir);

    // Called after a preview arrived.
    std::function<void()> loaded;

    // Null until downloaded; asking starts the download.
    QPixmap get(const QString &url);
    void clear();

private:
    QCache<QString, QPixmap> memory_{400};
    QSet<QString> pending_;
    QSet<QString> failed_;
    QNetworkAccessManager network_;
};

} // namespace ui
