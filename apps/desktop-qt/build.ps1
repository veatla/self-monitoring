# Builds the app, copies the Qt DLLs next to the exe and runs the tests.
$ErrorActionPreference = "Stop"
$env:PATH = "C:\Qt\Tools\mingw1510_64\bin;C:\Qt\6.12.1\mingw_64\bin;$env:PATH"
$cmake = "C:\Qt\Tools\CMake_64\bin\cmake.exe"
Push-Location $PSScriptRoot
try {
    & $cmake --preset mingw
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    & $cmake --build --preset mingw
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    # Deploy first: the tests run from the same folder and need its SQLite plugin.
    & windeployqt --no-translations --compiler-runtime build\control-myself.exe
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    & "C:\Qt\Tools\CMake_64\bin\ctest.exe" --test-dir build --output-on-failure
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
