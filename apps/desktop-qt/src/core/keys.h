#pragma once

#include <QString>

#include <optional>

namespace cm {

// Windows virtual key code of a game pause key such as "Esc", "F5" or "P".
std::optional<unsigned> keyToVk(const QString &key);

} // namespace cm
