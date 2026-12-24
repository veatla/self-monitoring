#include "single_instance.h"

#include <windows.h>

namespace win {

bool claimSingleInstance() {
    // The handle is kept open on purpose for as long as the process lives.
    const HANDLE mutex = CreateMutexW(nullptr, FALSE, L"Local\\control-myself-instance");
    return mutex && GetLastError() != ERROR_ALREADY_EXISTS;
}

} // namespace win
