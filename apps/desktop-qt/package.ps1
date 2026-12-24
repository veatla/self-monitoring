# Builds the installer from an already built exe. Needs windeployqt and the MinGW
# runtime in PATH, and Inno Setup 6.
param([Parameter(Mandatory)][string]$Version)
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    $dist = "build\dist"
    if (Test-Path $dist) { Remove-Item -Recurse -Force $dist }
    New-Item -ItemType Directory $dist | Out-Null
    Copy-Item build\control-myself.exe $dist
    & windeployqt --no-translations --compiler-runtime "$dist\control-myself.exe"
    if ($LASTEXITCODE) { exit $LASTEXITCODE }

    $iscc = (Get-Command iscc -ErrorAction SilentlyContinue).Source
    if (-not $iscc) { $iscc = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe" }
    & $iscc "/DVersion=$Version" installer.iss
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
