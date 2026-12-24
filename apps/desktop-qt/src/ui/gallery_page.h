#pragma once

#include "media/media_api.h"
#include "media/uploader.h"
#include "thumbs.h"

#include <QHash>
#include <QList>
#include <QPointer>
#include <QWidget>

class QLabel;
class QProgressBar;
class QPushButton;
class QScrollArea;
class QVBoxLayout;

namespace ui {
class TileGrid;
}

// The gallery: a timeline by day, albums (one per day), uploads and the viewer.
class GalleryPage : public QWidget {
public:
    GalleryPage(cm::media::Api &api, cm::media::Uploader &uploader, const QString &thumbCacheDir,
                QWidget *parent = nullptr);
    ~GalleryPage() override;

    // Forgets everything, for example after the account changed.
    void reset();
    // A file was added or removed, here or on another device.
    void mediaChanged();
    // The viewer is a window of its own, so hiding the page does not hide it.
    void closeViewer();

protected:
    void showEvent(QShowEvent *event) override;
    // Files dropped on the page are uploaded.
    void dragEnterEvent(QDragEnterEvent *event) override;
    void dropEvent(QDropEvent *event) override;

private:
    // Switches the view or album and starts from the top.
    void show_(bool albums, const QString &day = {});
    void load(bool reset);
    // Re-reads everything loaded so far, so files added and deleted elsewhere show up
    // while the part already scrolled through stays.
    void refresh();
    void fetchLoaded(const QJsonValue &before, QList<cm::media::Item> collected);
    void loadMoreIfNeeded();
    bool hasMore() const;
    void render();
    void renderUploads();
    void open(const cm::media::Item &item);

    cm::media::Api &api_;
    cm::media::Uploader &uploader_;
    ui::Thumbs thumbs_;

    bool albumsView_ = false;
    QString album_; // day of the opened album, empty for the whole timeline
    QList<cm::media::Item> items_;
    QList<cm::media::Album> albums_;
    QJsonValue nextBefore_;
    QString nextAlbum_;
    bool loading_ = false;
    bool loaded_ = false;
    bool started_ = false;
    // Bumped on every reset so a slow response for the previous view is ignored.
    int generation_ = 0;
    QPointer<QWidget> viewer_;

    QPushButton *timelineTab_;
    QPushButton *albumsTab_;
    QPushButton *back_;
    QLabel *albumTitle_;
    QLabel *error_;
    QLabel *empty_;
    QLabel *more_;
    QVBoxLayout *uploads_;
    QHash<int, QProgressBar *> progress_;
    QVBoxLayout *content_;
    QScrollArea *scroll_;
};
