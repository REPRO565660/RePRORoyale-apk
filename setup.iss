[Setup]
AppId={{6E0B3C52-6C1B-4B0B-9C43-5C0B7A5E2F18}
AppName=Счётчик Pro
AppVersion=1.0.1
AppPublisher=REPRO5656
DefaultDirName={autopf}\SchetchikPro
PrivilegesRequired=lowest
DisableProgramGroupPage=yes
OutputDir=dist
OutputBaseFilename=SchetchikPro-Setup
SetupIconFile=build\app.ico
UninstallDisplayIcon={app}\SchetchikPro.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=force

[Languages]
Name: "ru"; MessagesFile: "compiler:Languages\Russian.isl"

[Tasks]
Name: "desktop"; Description: "Значок на рабочем столе"

[Files]
Source: "dist\SchetchikPro\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{autoprograms}\Счётчик Pro"; Filename: "{app}\SchetchikPro.exe"
Name: "{autodesktop}\Счётчик Pro"; Filename: "{app}\SchetchikPro.exe"; Tasks: desktop

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueName: "SchetchikPro"; ValueType: none; Flags: uninsdeletevalue

[Run]
Filename: "{app}\SchetchikPro.exe"; Description: "Запустить Счётчик Pro"; Flags: nowait postinstall skipifsilent
