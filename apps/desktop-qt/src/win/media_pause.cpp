#include "media_pause.h"

#include <QProcess>
#include <QString>

namespace win {
namespace {

// MinGW ships no headers for Windows.Media.Control, so Windows PowerShell,
// which projects WinRT itself, does the call.
const char *kScript = R"(
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
function Wait-Operation($operation, $type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    $task.Wait(5000) | Out-Null
    $task.Result
}
$type = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$manager = Wait-Operation ($type::RequestAsync()) $type
foreach ($session in $manager.GetSessions()) {
    if ($session.GetPlaybackInfo().PlaybackStatus -eq 'Playing') {
        Wait-Operation ($session.TryPauseAsync()) ([bool]) | Out-Null
    }
}
)";

} // namespace

void pauseMedia() {
    const QString script = QString::fromLatin1(kScript);
    const QByteArray utf16(reinterpret_cast<const char *>(script.utf16()), script.size() * 2);
    QProcess process;
    process.setProgram("powershell.exe");
    process.setArguments({"-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                          "-EncodedCommand", QString::fromLatin1(utf16.toBase64())});
    process.setCreateProcessArgumentsModifier([](QProcess::CreateProcessArguments *args) {
        args->flags |= 0x08000000; // CREATE_NO_WINDOW
    });
    if (!process.startDetached())
        qWarning("cannot start powershell to pause media");
}

} // namespace win
