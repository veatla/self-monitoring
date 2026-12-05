#pragma once

#include <QSet>
#include <QString>

#include <optional>

// What the watcher needs to know about the rest of the system.
namespace win {

struct Foreground {
    unsigned long pid = 0;
    QString exe; // file name only
    bool fullscreen = false;
};

std::optional<Foreground> foreground();
// Lower-case names of all running executables.
QSet<QString> runningExes();
bool isAlive(unsigned long pid);
// Seconds since the last keyboard or mouse input.
int idleSecs();

} // namespace win
