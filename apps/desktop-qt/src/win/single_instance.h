#pragma once

namespace win {

// False if a copy of the app is already running in this session. The claim is
// released by Windows when the process ends.
bool claimSingleInstance();

} // namespace win
