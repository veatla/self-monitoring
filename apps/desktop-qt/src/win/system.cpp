#include "system.h"

#include <windows.h>
#include <tlhelp32.h>

namespace win {
namespace {

std::optional<QString> exeOf(DWORD pid) {
    HANDLE process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid);
    if (!process)
        return std::nullopt;
    wchar_t path[520];
    DWORD length = 520;
    const BOOL ok = QueryFullProcessImageNameW(process, 0, path, &length);
    CloseHandle(process);
    if (!ok)
        return std::nullopt;
    return QString::fromWCharArray(path, length).section('\\', -1);
}

bool coversMonitor(HWND window) {
    RECT rect;
    MONITORINFO info{};
    info.cbSize = sizeof(info);
    if (!GetWindowRect(window, &rect)
        || !GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &info))
        return false;
    const RECT &m = info.rcMonitor;
    return rect.left <= m.left && rect.top <= m.top && rect.right >= m.right
        && rect.bottom >= m.bottom;
}

} // namespace

std::optional<Foreground> foreground() {
    HWND window = GetForegroundWindow();
    if (!window)
        return std::nullopt;
    DWORD pid = 0;
    GetWindowThreadProcessId(window, &pid);
    if (pid == 0)
        return std::nullopt;
    const auto exe = exeOf(pid);
    if (!exe)
        return std::nullopt;
    return Foreground{pid, *exe, coversMonitor(window)};
}

QSet<QString> runningExes() {
    QSet<QString> names;
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE)
        return names;
    PROCESSENTRY32W entry{};
    entry.dwSize = sizeof(entry);
    for (BOOL more = Process32FirstW(snapshot, &entry); more;
         more = Process32NextW(snapshot, &entry))
        names.insert(QString::fromWCharArray(entry.szExeFile).toLower());
    CloseHandle(snapshot);
    return names;
}

bool isAlive(unsigned long pid) {
    HANDLE process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid);
    if (!process)
        return false;
    DWORD code = 0;
    const BOOL ok = GetExitCodeProcess(process, &code);
    CloseHandle(process);
    return ok && code == STILL_ACTIVE;
}

int idleSecs() {
    LASTINPUTINFO info{};
    info.cbSize = sizeof(info);
    if (!GetLastInputInfo(&info))
        return 0;
    return static_cast<int>((GetTickCount() - info.dwTime) / 1000);
}

} // namespace win
