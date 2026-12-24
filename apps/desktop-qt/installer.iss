; Built by package.ps1. Installs per user, so updates need no administrator rights.
#ifndef Version
  #error Pass /DVersion=x.y.z
#endif

[Setup]
AppId={{8F3B6C52-1A7D-4E0B-9C35-6D2A4F7B81E4}
AppName=control-myself
AppVersion={#Version}
DefaultDirName={localappdata}\Programs\control-myself
DisableDirPage=yes
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
; The app may still be quitting when an update starts.
CloseApplications=force
RestartApplications=no
OutputDir=build
OutputBaseFilename=control-myself-setup-v{#Version}

[Files]
Source: "build\dist\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{userprograms}\control-myself"; Filename: "{app}\control-myself.exe"

[Run]
; Without skipifsilent this also starts the app again after a silent update.
Filename: "{app}\control-myself.exe"; Flags: nowait postinstall
