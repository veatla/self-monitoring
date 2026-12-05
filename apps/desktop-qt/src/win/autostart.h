#pragma once

// Launch at Windows logon through the registry Run key.
namespace win::autostart {

bool isEnabled();
void setEnabled(bool enabled);
// If autostart is on, points it at the exe that is running now. Debug builds never touch it.
void refresh();

} // namespace win::autostart
