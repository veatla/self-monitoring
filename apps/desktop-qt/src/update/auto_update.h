#pragma once

#include <QString>

#include <functional>

class QObject;

namespace cm::update {

// Checks GitHub Releases, downloads a newer installer and runs it once `canRestart`
// allows. Does nothing for a build that was not installed by the installer.
// Returns what to call with a release version announced by the server.
std::function<void(const QString &)> start(QObject *parent, std::function<bool()> canRestart);

} // namespace cm::update
