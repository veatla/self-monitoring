#pragma once

#include <QByteArray>
#include <QString>

#include <functional>

class QObject;

namespace cm::media {

// A small JPEG frame of a video file, or nothing when it cannot be decoded here.
// `done` is called later, unless `context` is destroyed first.
void makeVideoThumb(const QString &path, QObject *context,
                    std::function<void(const QByteArray &jpeg)> done);

} // namespace cm::media
