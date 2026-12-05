#include "video_thumb.h"

#include <QBuffer>
#include <QImage>
#include <QMediaPlayer>
#include <QTimer>
#include <QUrl>
#include <QVideoFrame>
#include <QVideoSink>

#include <algorithm>
#include <memory>

namespace cm::media {
namespace {

constexpr int kThumbSize = 360;
constexpr int kTimeoutMs = 10'000;

QByteArray toJpeg(const QImage &image) {
    if (image.isNull())
        return {};
    const QImage small = std::max(image.width(), image.height()) > kThumbSize
        ? image.scaled(kThumbSize, kThumbSize, Qt::KeepAspectRatio, Qt::SmoothTransformation)
        : image;
    QByteArray data;
    QBuffer buffer(&data);
    buffer.open(QIODevice::WriteOnly);
    small.save(&buffer, "JPEG", 80);
    return data;
}

} // namespace

void makeVideoThumb(const QString &path, QObject *context,
                    std::function<void(const QByteArray &)> done) {
    // Everything lives under `job`; without an audio output the playback is silent.
    auto *job = new QObject(context);
    auto *player = new QMediaPlayer(job);
    auto *sink = new QVideoSink(job);
    player->setVideoSink(sink);

    struct State {
        QImage last;
        qint64 target = 0;
        bool sought = false;
        bool finished = false;
    };
    auto state = std::make_shared<State>();

    const auto finish = [job, player, state, done] {
        if (state->finished)
            return;
        state->finished = true;
        // Not from inside the player's own signal.
        QTimer::singleShot(0, job, [job, player, state, done] {
            player->stop();
            job->deleteLater();
            done(toJpeg(state->last));
        });
    };

    QObject::connect(player, &QMediaPlayer::mediaStatusChanged, job,
                     [player, state, finish](QMediaPlayer::MediaStatus status) {
                         if (status == QMediaPlayer::LoadedMedia && !state->sought) {
                             state->sought = true;
                             // One second in, or the middle of a very short clip.
                             state->target = std::min<qint64>(1000, player->duration() / 2);
                             player->setPosition(state->target);
                             player->play();
                         } else if (status == QMediaPlayer::EndOfMedia
                                    || status == QMediaPlayer::InvalidMedia) {
                             finish();
                         }
                     });
    QObject::connect(sink, &QVideoSink::videoFrameChanged, job,
                     [state, finish](const QVideoFrame &frame) {
                         if (state->finished || !state->sought || !frame.isValid())
                             return;
                         const QImage image = frame.toImage();
                         if (image.isNull())
                             return;
                         state->last = image;
                         const qint64 at = frame.startTime() / 1000;
                         if (frame.startTime() < 0 || at >= state->target - 100)
                             finish();
                     });
    QObject::connect(player, &QMediaPlayer::errorOccurred, job, [finish] { finish(); });
    QTimer::singleShot(kTimeoutMs, job, finish);

    player->setSource(QUrl::fromLocalFile(path));
}

} // namespace cm::media
