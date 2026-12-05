#include "keys.h"

namespace cm {

std::optional<unsigned> keyToVk(const QString &key) {
    const QString k = key.trimmed().toLower();
    if (k == "esc" || k == "escape")
        return 0x1B;
    if (k == "pause")
        return 0x13;
    if (k == "space")
        return 0x20;
    if (k == "enter" || k == "return")
        return 0x0D;
    if (k == "tab")
        return 0x09;
    if (k.startsWith('f') && k.size() > 1) {
        bool ok = false;
        const int n = k.mid(1).toInt(&ok);
        if (ok && n >= 1 && n <= 12)
            return 0x70 + n - 1;
    }
    if (k.size() == 1 && k[0].unicode() < 128 && k[0].isLetterOrNumber())
        return k[0].toUpper().unicode();
    return std::nullopt;
}

} // namespace cm
