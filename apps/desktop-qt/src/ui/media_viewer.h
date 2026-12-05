#pragma once

#include "media/media_api.h"

#include <QWidget>

#include <functional>

namespace ui {

// Window with one photo or a video player. Deletes itself when closed.
// `remove` asks the server to delete the file and reports the error, if any.
QWidget *mediaViewer(const cm::media::Item &item,
                     std::function<void(cm::media::Api::Done)> remove);

} // namespace ui
