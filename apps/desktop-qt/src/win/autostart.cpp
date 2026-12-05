#include "autostart.h"

#include <QCoreApplication>
#include <QDir>
#include <QSettings>

namespace win::autostart {
namespace {

// Same value name as the Tauri app, so its entry is overwritten.
const QString kName = QStringLiteral("Self Monitoring");
const QString kRun = QStringLiteral(
    "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run");
// Task Manager keeps its own "disabled" flag here.
const QString kApproved = QStringLiteral(
    "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\"
    "StartupApproved\\Run");

bool disabledInTaskManager() {
    const QByteArray flag = QSettings(kApproved, QSettings::NativeFormat).value(kName).toByteArray();
    return !flag.isEmpty() && (flag[0] & 1);
}

} // namespace

bool isEnabled() {
    return QSettings(kRun, QSettings::NativeFormat).contains(kName) && !disabledInTaskManager();
}

void setEnabled(bool enabled) {
    QSettings run(kRun, QSettings::NativeFormat);
    if (!enabled) {
        run.remove(kName);
        return;
    }
    // Quoted, otherwise paths with spaces break.
    run.setValue(kName, '"' + QDir::toNativeSeparators(QCoreApplication::applicationFilePath())
                            + '"');
    QSettings(kApproved, QSettings::NativeFormat).remove(kName);
}

void refresh() {
#ifdef NDEBUG
    if (isEnabled())
        setEnabled(true);
#endif
}

} // namespace win::autostart
