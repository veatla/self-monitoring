#include "gallery_page.h"

#include "media_viewer.h"
#include "tile_grid.h"

#include <QDateTime>
#include <QDragEnterEvent>
#include <QFileDialog>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QLabel>
#include <QMimeData>
#include <QProgressBar>
#include <QPushButton>
#include <QScrollArea>
#include <QScrollBar>
#include <QTimer>
#include <QVBoxLayout>

#include <algorithm>

using cm::media::Album;
using cm::media::Item;

namespace {

// Load the next page when less than this is left below the screen.
constexpr int kPreloadPx = 800;

QString dayTitle(const QDate &date) {
    const QDate today = QDate::currentDate();
    if (date == today)
        return "Сегодня";
    if (date == today.addDays(-1))
        return "Вчера";
    QString title = QLocale(QLocale::Russian)
                        .toString(date, date.year() == today.year() ? "dddd, d MMMM"
                                                                    : "dddd, d MMMM yyyy");
    if (!title.isEmpty())
        title[0] = title[0].toUpper();
    return title;
}

QString when(qint64 ms) {
    return QLocale(QLocale::Russian)
        .toString(QDateTime::fromMSecsSinceEpoch(ms), "d MMMM yyyy, HH:mm");
}

void clear(QLayout *layout) {
    while (QLayoutItem *item = layout->takeAt(0)) {
        if (QWidget *widget = item->widget()) {
            // The widget may be the one whose click got us here.
            widget->hide();
            widget->deleteLater();
        }
        delete item;
    }
}

} // namespace

GalleryPage::GalleryPage(cm::media::Api &api, cm::media::Uploader &uploader,
                         const QString &thumbCacheDir, QWidget *parent)
    : QWidget(parent), api_(api), uploader_(uploader), thumbs_(thumbCacheDir) {
    setAcceptDrops(true);

    auto *add = new QPushButton("Загрузить файлы…");
    add->setObjectName("add");
    timelineTab_ = new QPushButton("Лента");
    timelineTab_->setObjectName("timeline");
    albumsTab_ = new QPushButton("Альбомы");
    albumsTab_->setObjectName("albums");
    for (QPushButton *tab : {timelineTab_, albumsTab_})
        tab->setCheckable(true);
    back_ = new QPushButton("← К альбомам");
    albumTitle_ = new QLabel;
    albumTitle_->setObjectName("heading");
    auto *bar = new QHBoxLayout;
    bar->addWidget(timelineTab_);
    bar->addWidget(albumsTab_);
    bar->addWidget(back_);
    bar->addWidget(albumTitle_);
    bar->addStretch();
    bar->addWidget(add);

    error_ = new QLabel;
    error_->setObjectName("error");
    error_->setWordWrap(true);

    auto *body = new QWidget;
    auto *bodyLayout = new QVBoxLayout(body);
    uploads_ = new QVBoxLayout;
    content_ = new QVBoxLayout;
    empty_ = new QLabel;
    empty_->setObjectName("muted");
    empty_->setWordWrap(true);
    more_ = new QLabel("Загрузка...");
    more_->setObjectName("muted");
    more_->setAlignment(Qt::AlignCenter);
    bodyLayout->addLayout(uploads_);
    bodyLayout->addLayout(content_);
    bodyLayout->addWidget(empty_);
    bodyLayout->addWidget(more_);
    bodyLayout->addStretch();

    scroll_ = new QScrollArea;
    scroll_->setWidgetResizable(true);
    scroll_->setFrameShape(QFrame::NoFrame);
    scroll_->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
    scroll_->setWidget(body);

    auto *layout = new QVBoxLayout(this);
    layout->addLayout(bar);
    layout->addWidget(error_);
    layout->addWidget(scroll_, 1);

    connect(add, &QPushButton::clicked, this, [this] {
        const QStringList paths = QFileDialog::getOpenFileNames(
            this, "Фото и видео", {},
            "Фото и видео (*.jpg *.jpeg *.png *.webp *.gif *.heic *.heif *.mp4 *.mov *.webm "
            "*.3gp *.mkv)");
        if (!paths.isEmpty())
            uploader_.add(paths);
    });
    connect(timelineTab_, &QPushButton::clicked, this, [this] { show_(false); });
    connect(albumsTab_, &QPushButton::clicked, this, [this] { show_(true); });
    connect(back_, &QPushButton::clicked, this, [this] { show_(true); });
    connect(scroll_->verticalScrollBar(), &QScrollBar::valueChanged, this,
            [this] { loadMoreIfNeeded(); });

    thumbs_.loaded = [this] {
        for (QWidget *grid : scroll_->widget()->findChildren<QWidget *>("grid"))
            grid->update();
    };
    uploader_.listChanged = [this] { renderUploads(); };
    uploader_.progressed = [this](int id) {
        for (const auto &upload : uploader_.uploads())
            if (upload.id == id && progress_.contains(id))
                progress_[id]->setValue(static_cast<int>(upload.progress * 100));
    };
    uploader_.uploaded = [this] {
        if (started_ && !albumsView_)
            refresh();
    };

    render();
    renderUploads();
}

GalleryPage::~GalleryPage() {
    uploader_.listChanged = nullptr;
    uploader_.progressed = nullptr;
    uploader_.uploaded = nullptr;
    delete viewer_;
}

void GalleryPage::reset() {
    ++generation_;
    started_ = loading_ = loaded_ = false;
    albumsView_ = false;
    album_.clear();
    items_.clear();
    albums_.clear();
    nextBefore_ = QJsonValue();
    nextAlbum_.clear();
    thumbs_.clear();
    delete viewer_;
    error_->clear();
    render();
    if (isVisible()) {
        started_ = true;
        load(true);
    }
}

void GalleryPage::closeViewer() {
    if (viewer_)
        viewer_->close();
}

void GalleryPage::mediaChanged() {
    if (!started_)
        return;
    if (albumsView_)
        load(true);
    else
        refresh();
}

void GalleryPage::showEvent(QShowEvent *event) {
    QWidget::showEvent(event);
    if (!started_) {
        started_ = true;
        load(true);
    }
}

void GalleryPage::dragEnterEvent(QDragEnterEvent *event) {
    if (event->mimeData()->hasUrls())
        event->acceptProposedAction();
}

void GalleryPage::dropEvent(QDropEvent *event) {
    QStringList paths;
    for (const QUrl &url : event->mimeData()->urls())
        if (url.isLocalFile() && QFileInfo(url.toLocalFile()).isFile())
            paths << url.toLocalFile();
    if (!paths.isEmpty()) {
        uploader_.add(paths);
        event->acceptProposedAction();
    }
}

void GalleryPage::show_(bool albums, const QString &day) {
    albumsView_ = albums;
    album_ = day;
    items_.clear();
    albums_.clear();
    nextBefore_ = QJsonValue();
    nextAlbum_.clear();
    loaded_ = false;
    started_ = true;
    scroll_->verticalScrollBar()->setValue(0);
    renderUploads();
    load(true);
}

bool GalleryPage::hasMore() const {
    return albumsView_ ? !nextAlbum_.isEmpty() : nextBefore_.isObject();
}

void GalleryPage::load(bool reset) {
    if (loading_ && !reset)
        return;
    if (reset)
        ++generation_;
    const int mine = generation_;
    loading_ = true;
    error_->clear();
    render();
    const QPointer<GalleryPage> self(this);
    const auto finish = [self, mine](const QString &error) {
        self->loading_ = false;
        if (error.isEmpty())
            self->loaded_ = true;
        self->error_->setText(error);
        self->render();
        // After the layout settled; not after a failure, which would loop.
        if (error.isEmpty())
            QTimer::singleShot(50, self.data(), [self] { self->loadMoreIfNeeded(); });
    };
    if (albumsView_) {
        api_.albums(reset ? QString() : nextAlbum_,
                    [self, mine, reset, finish](const cm::media::Albums &page,
                                                const QString &error) {
                        if (!self || mine != self->generation_)
                            return;
                        if (error.isEmpty()) {
                            self->albums_ = reset ? page.albums : self->albums_ + page.albums;
                            self->nextAlbum_ = page.nextBefore;
                        }
                        finish(error);
                    });
    } else {
        api_.list(reset ? QJsonValue() : nextBefore_, album_,
                  [self, mine, reset, finish](const cm::media::Page &page, const QString &error) {
                      if (!self || mine != self->generation_)
                          return;
                      if (error.isEmpty()) {
                          self->items_ = reset ? page.items : self->items_ + page.items;
                          self->nextBefore_ = page.nextBefore;
                      }
                      finish(error);
                  });
    }
}

void GalleryPage::refresh() {
    // Nothing loaded yet: a normal load is the same thing.
    if (!loaded_) {
        load(true);
        return;
    }
    // Supersedes any request in flight and holds back scrolling until it is done.
    ++generation_;
    loading_ = true;
    fetchLoaded({}, {});
}

// Reads pages from the top until the oldest file on screen is covered.
void GalleryPage::fetchLoaded(const QJsonValue &before, QList<Item> collected) {
    const int mine = generation_;
    const QPointer<GalleryPage> self(this);
    api_.list(before, album_,
              [self, mine, collected](const cm::media::Page &page, const QString &error) {
                  if (!self || mine != self->generation_)
                      return;
                  if (!error.isEmpty()) {
                      self->loading_ = false;
                      self->error_->setText(error);
                      self->render();
                      return;
                  }
                  const QList<Item> all = collected + page.items;
                  bool covered = self->items_.isEmpty() || !page.nextBefore.isObject();
                  if (!covered && !all.isEmpty()) {
                      const Item &oldest = self->items_.constLast();
                      covered = all.constLast().takenAt < oldest.takenAt
                          || std::any_of(all.cbegin(), all.cend(),
                                         [&](const Item &i) { return i.id == oldest.id; });
                  }
                  if (!covered) {
                      self->fetchLoaded(page.nextBefore, all);
                      return;
                  }
                  self->items_ = all;
                  self->nextBefore_ = page.nextBefore;
                  self->loading_ = false;
                  self->error_->clear();
                  // Previews that failed before may exist by now.
                  self->thumbs_.clear();
                  self->render();
                  QTimer::singleShot(50, self.data(), [self] { self->loadMoreIfNeeded(); });
              });
}

void GalleryPage::loadMoreIfNeeded() {
    const QScrollBar *bar = scroll_->verticalScrollBar();
    if (isVisible() && !loading_ && error_->text().isEmpty() && hasMore()
        && bar->maximum() - bar->value() < kPreloadPx)
        load(false);
}

void GalleryPage::render() {
    timelineTab_->setChecked(!albumsView_);
    albumsTab_->setChecked(albumsView_);
    const bool inAlbum = !album_.isEmpty();
    timelineTab_->setVisible(!inAlbum);
    albumsTab_->setVisible(!inAlbum);
    back_->setVisible(inAlbum);
    albumTitle_->setVisible(inAlbum);
    if (inAlbum)
        albumTitle_->setText(dayTitle(QDate::fromString(album_, Qt::ISODate)));

    const int scrolled = scroll_->verticalScrollBar()->value();
    clear(content_);
    if (albumsView_) {
        QList<ui::TileGrid::Tile> tiles;
        for (const Album &a : std::as_const(albums_)) {
            const QString title = dayTitle(QDate::fromString(a.day, Qt::ISODate));
            tiles.append({a.coverThumbUrl, false, title, QString::number(a.count), title});
        }
        auto *grid = new ui::TileGrid(thumbs_, 150);
        grid->setObjectName("grid");
        grid->setTiles(tiles);
        grid->clicked = [this](int i) { show_(false, albums_.value(i).day); };
        content_->addWidget(grid);
    } else {
        // Split by local day; the list is already newest first.
        for (qsizetype start = 0; start < items_.size();) {
            const QDate day = QDateTime::fromMSecsSinceEpoch(items_[start].takenAt).date();
            QList<Item> group;
            QList<ui::TileGrid::Tile> tiles;
            for (; start < items_.size()
                   && QDateTime::fromMSecsSinceEpoch(items_[start].takenAt).date() == day;
                 ++start) {
                const Item &item = items_[start];
                group.append(item);
                tiles.append({item.thumbUrl, item.video, {}, {}, when(item.takenAt)});
            }
            if (!inAlbum) {
                auto *title = new QLabel(dayTitle(day));
                content_->addWidget(title);
            }
            auto *grid = new ui::TileGrid(thumbs_, 110);
            grid->setObjectName("grid");
            grid->setTiles(tiles);
            grid->clicked = [this, group](int i) { open(group.value(i)); };
            content_->addWidget(grid);
        }
    }

    const bool nothing = albumsView_ ? albums_.isEmpty()
                                     : items_.isEmpty() && uploader_.uploads().isEmpty();
    if (albumsView_)
        empty_->setText("Альбомов пока нет. Они появляются сами, по одному на каждый день.");
    else if (inAlbum)
        empty_->setText("В этот день ничего нет.");
    else
        empty_->setText("Пока пусто. Загрузите фото или видео или перетащите файлы сюда.");
    empty_->setVisible(loaded_ && !loading_ && nothing && error_->text().isEmpty());
    more_->setVisible(loading_);
    // The grids get their height during the next layout pass.
    QTimer::singleShot(0, this, [this, scrolled] { scroll_->verticalScrollBar()->setValue(scrolled); });
}

void GalleryPage::renderUploads() {
    progress_.clear();
    clear(uploads_);
    if (albumsView_)
        return;
    for (const auto &upload : uploader_.uploads()) {
        auto *row = new QWidget;
        auto *line = new QHBoxLayout(row);
        line->setContentsMargins(0, 0, 0, 0);
        auto *name = new QLabel(QFileInfo(upload.path).fileName());
        name->setTextFormat(Qt::PlainText);
        line->addWidget(name);
        const int id = upload.id;
        if (upload.error.isEmpty()) {
            auto *bar = new QProgressBar;
            bar->setRange(0, 100);
            bar->setValue(static_cast<int>(upload.progress * 100));
            bar->setTextVisible(false);
            bar->setFixedHeight(8);
            progress_.insert(id, bar);
            line->addWidget(bar, 1);
        } else {
            auto *error = new QLabel(upload.error);
            error->setObjectName("error");
            error->setTextFormat(Qt::PlainText);
            error->setWordWrap(true);
            line->addWidget(error, 1);
            auto *retry = new QPushButton("Повторить");
            retry->setObjectName("retry");
            line->addWidget(retry);
            connect(retry, &QPushButton::clicked, this, [this, id] { uploader_.retry(id); });
        }
        auto *cancel = new QPushButton(upload.error.isEmpty() ? "Отменить" : "Убрать");
        cancel->setObjectName("cancel");
        line->addWidget(cancel);
        connect(cancel, &QPushButton::clicked, this, [this, id] { uploader_.cancel(id); });
        uploads_->addWidget(row);
    }
    if (!uploader_.uploads().isEmpty())
        empty_->hide();
}

void GalleryPage::open(const Item &item) {
    delete viewer_;
    const QPointer<GalleryPage> self(this);
    const QString id = item.id;
    viewer_ = ui::mediaViewer(item, [self, id](cm::media::Api::Done done) {
        if (!self)
            return;
        self->api_.remove(id, [self, id, done](const QString &error) {
            if (self && error.isEmpty()) {
                self->items_.removeIf([&](const Item &i) { return i.id == id; });
                self->render();
            }
            done(error);
        });
    });
    viewer_->show();
}
