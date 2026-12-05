#include "media_viewer.h"

#include <QAudioOutput>
#include <QBuffer>
#include <QDateTime>
#include <QDesktopServices>
#include <QHBoxLayout>
#include <QImageReader>
#include <QLabel>
#include <QMediaPlayer>
#include <QMessageBox>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QPainter>
#include <QPointer>
#include <QPushButton>
#include <QSlider>
#include <QUrl>
#include <QVBoxLayout>
#include <QVideoWidget>

namespace ui {
namespace {

// A picture scaled to the available space.
class PhotoView : public QWidget {
public:
    PhotoView() { setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Expanding); }

    void setImage(const QImage &image) {
        image_ = image;
        message_.clear();
        update();
    }
    void setMessage(const QString &message) {
        message_ = message;
        update();
    }

protected:
    void paintEvent(QPaintEvent *) override {
        QPainter painter(this);
        if (image_.isNull()) {
            painter.setPen(QColor("#9f9fa9"));
            painter.drawText(rect(), Qt::AlignCenter | Qt::TextWordWrap, message_);
            return;
        }
        painter.setRenderHint(QPainter::SmoothPixmapTransform);
        QSize size = image_.size();
        if (size.width() > width() || size.height() > height())
            size.scale(this->size(), Qt::KeepAspectRatio);
        painter.drawImage(
            QRect(QPoint((width() - size.width()) / 2, (height() - size.height()) / 2), size),
            image_);
    }

private:
    QImage image_;
    QString message_ = "Загрузка...";
};

QWidget *photo(const QUrl &url) {
    auto *view = new PhotoView;
    auto *network = new QNetworkAccessManager(view);
    QNetworkReply *reply = network->get(QNetworkRequest(url));
    QObject::connect(reply, &QNetworkReply::finished, view, [view, reply] {
        reply->deleteLater();
        if (reply->error() != QNetworkReply::NoError) {
            view->setMessage("Не удалось загрузить файл: " + reply->errorString());
            return;
        }
        QByteArray data = reply->readAll();
        QBuffer buffer(&data);
        QImageReader reader(&buffer);
        reader.setAutoTransform(true); // EXIF rotation
        const QImage image = reader.read();
        if (image.isNull())
            view->setMessage("Этот формат здесь не показывается, откройте файл в браузере");
        else
            view->setImage(image);
    });
    return view;
}

QString clock(qint64 ms) {
    return QString("%1:%2").arg(ms / 60000).arg(ms / 1000 % 60, 2, 10, QChar('0'));
}

QWidget *video(const QUrl &url) {
    auto *box = new QWidget;
    auto *screen = new QVideoWidget;
    auto *player = new QMediaPlayer(box);
    auto *audio = new QAudioOutput(box);
    player->setAudioOutput(audio);
    player->setVideoOutput(screen);

    auto *play = new QPushButton("Пауза");
    auto *position = new QSlider(Qt::Horizontal);
    auto *time = new QLabel("0:00");
    auto *mute = new QPushButton("Без звука");
    mute->setCheckable(true);
    auto *error = new QLabel;
    error->setObjectName("error");
    error->setWordWrap(true);
    error->hide();

    auto *controls = new QHBoxLayout;
    controls->addWidget(play);
    controls->addWidget(position, 1);
    controls->addWidget(time);
    controls->addWidget(mute);
    auto *layout = new QVBoxLayout(box);
    layout->setContentsMargins(0, 0, 0, 0);
    layout->addWidget(screen, 1);
    layout->addWidget(error);
    layout->addLayout(controls);

    QObject::connect(play, &QPushButton::clicked, player, [player] {
        if (player->playbackState() == QMediaPlayer::PlayingState)
            player->pause();
        else
            player->play();
    });
    QObject::connect(player, &QMediaPlayer::playbackStateChanged, play,
                     [play](QMediaPlayer::PlaybackState state) {
                         play->setText(state == QMediaPlayer::PlayingState ? "Пауза" : "Играть");
                     });
    QObject::connect(player, &QMediaPlayer::durationChanged, position,
                     [position](qint64 ms) { position->setRange(0, static_cast<int>(ms)); });
    QObject::connect(player, &QMediaPlayer::positionChanged, box,
                     [position, time, player](qint64 ms) {
                         if (!position->isSliderDown())
                             position->setValue(static_cast<int>(ms));
                         time->setText(clock(ms) + " / " + clock(player->duration()));
                     });
    QObject::connect(position, &QSlider::sliderMoved, player,
                     [player](int ms) { player->setPosition(ms); });
    QObject::connect(mute, &QPushButton::toggled, audio, &QAudioOutput::setMuted);
    QObject::connect(player, &QMediaPlayer::errorOccurred, error,
                     [error](QMediaPlayer::Error, const QString &text) {
                         error->setText("Не удалось воспроизвести: " + text);
                         error->show();
                     });

    player->setSource(url);
    player->play();
    return box;
}

} // namespace

QWidget *mediaViewer(const cm::media::Item &item,
                     std::function<void(cm::media::Api::Done)> remove) {
    auto *window = new QWidget;
    window->setAttribute(Qt::WA_DeleteOnClose);
    window->setWindowTitle(QLocale(QLocale::Russian)
                               .toString(QDateTime::fromMSecsSinceEpoch(item.takenAt),
                                         "d MMMM yyyy, HH:mm"));
    window->resize(900, 700);

    const QUrl url = QUrl::fromEncoded(item.url.toUtf8());
    auto *browser = new QPushButton("Открыть в браузере");
    auto *erase = new QPushButton("Удалить");
    erase->setObjectName("delete");
    auto *status = new QLabel;
    status->setObjectName("error");
    status->setWordWrap(true);
    auto *bar = new QHBoxLayout;
    bar->addWidget(status, 1);
    bar->addWidget(browser);
    bar->addWidget(erase);

    auto *layout = new QVBoxLayout(window);
    layout->addLayout(bar);
    layout->addWidget(item.video ? video(url) : photo(url), 1);

    QObject::connect(browser, &QPushButton::clicked, window,
                     [url] { QDesktopServices::openUrl(url); });
    QObject::connect(erase, &QPushButton::clicked, window, [window, erase, status, remove] {
        QMessageBox box(QMessageBox::Question, "Удалить файл?",
                        "Файл будет удалён из хранилища. Это нельзя отменить.",
                        QMessageBox::NoButton, window);
        QPushButton *yes = box.addButton("Удалить", QMessageBox::DestructiveRole);
        box.addButton("Отмена", QMessageBox::RejectRole);
        box.exec();
        if (box.clickedButton() != yes)
            return;
        erase->setEnabled(false);
        QPointer<QWidget> alive(window);
        remove([alive, erase, status](const QString &error) {
            if (!alive)
                return;
            if (error.isEmpty()) {
                alive->close();
                return;
            }
            erase->setEnabled(true);
            status->setText(error);
        });
    });
    return window;
}

} // namespace ui
