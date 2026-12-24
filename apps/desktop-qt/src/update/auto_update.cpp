#include "auto_update.h"

#include "updater.h"

#include <QCoreApplication>
#include <QDir>
#include <QFile>
#include <QProcess>
#include <QStandardPaths>
#include <QTimer>

namespace cm::update {

namespace {

const char *const kLatestRelease =
    "https://api.github.com/repos/veatla/self-monitoring/releases/latest";
// Also gives the startup sync and the game watcher time to settle.
constexpr int kInstallRetryMs = 30000;

void install(const QString &installer) {
    // The installer replaces the files and starts the new version.
    if (QProcess::startDetached(installer, {"/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART"}))
        QCoreApplication::quit();
    else
        qWarning("cannot start the update installer");
}

} // namespace

std::function<void(const QString &)> start(QObject *parent, std::function<bool()> canRestart) {
    // Only the installer leaves an uninstaller next to the exe.
    if (!QFile::exists(QCoreApplication::applicationDirPath() + "/unins000.exe"))
        return [](const QString &) {};

    const QString downloadDir =
        QStandardPaths::writableLocation(QStandardPaths::TempLocation) + "/control-myself-update";
    // Drops whatever earlier updates left behind.
    QDir(downloadDir).removeRecursively();
    auto *updater = new Updater(
        QUrl(kLatestRelease), QVersionNumber::fromString(QCoreApplication::applicationVersion()),
        downloadDir);
    updater->setParent(parent);
    updater->finished = [](const QString &error) {
        if (!error.isEmpty())
            qWarning("update check failed: %s", qUtf8Printable(error));
    };
    // A newer release downloads over the same file, so one timer serves them all.
    const QString installer = downloadDir + "/control-myself-setup.exe";
    auto *timer = new QTimer(updater);
    timer->setInterval(kInstallRetryMs);
    QObject::connect(timer, &QTimer::timeout, updater,
                     [timer, canRestart = std::move(canRestart), installer] {
                         if (!canRestart())
                             return;
                         timer->stop();
                         install(installer);
                     });
    updater->ready = [timer](const QString &) { timer->start(); };
    updater->check();
    return [updater](const QString &version) { updater->announced(version); };
}

} // namespace cm::update
