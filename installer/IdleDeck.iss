; IdleDeck Desktop — Windows Setup Installer Script (Inno Setup 6)

#ifndef MyAppVersion
  #define MyAppVersion "0.3.0"
#endif

#define MyAppName "IdleDeck Desktop"
#define MyAppPublisher "IdleDeck"
#define MyAppURL "https://github.com/pannpanns/IdleDeck"
#define MyAppExeName "IdleDeck.exe"

[Setup]
AppId={{B7A3F91C-4E2A-4D88-9C1B-7F5D0A83E210}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} {#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}/issues
AppUpdatesURL={#MyAppURL}/releases
DefaultDirName={autopf}\IdleDeck
DefaultGroupName=IdleDeck
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
OutputDir=..\dist
OutputBaseFilename=IdleDeck-Setup-windows-x64
SetupIconFile=..\crates\idledeck-desktop\assets\idledeck.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
UninstallDisplayName={#MyAppName}
WizardStyle=modern
WizardImageFile=wizard-sidebar.bmp
WizardSmallImageFile=wizard-small.bmp
Compression=lzma2/ultra64
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=force
RestartApplications=yes
VersionInfoVersion={#MyAppVersion}.0
VersionInfoProductName={#MyAppName}
VersionInfoDescription=IdleDeck Desktop Setup Installer

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "Buat shortcut IdleDeck di Desktop"; GroupDescription: "Shortcut:"
Name: "autostart"; Description: "Jalankan IdleDeck otomatis saat Windows dinyalakan"; GroupDescription: "Startup:"; Flags: unchecked

[Files]
Source: "..\target\release\IdleDeck.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\crates\idledeck-desktop\assets\idledeck.ico"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\IdleDeck"; Filename: "{app}\{#MyAppExeName}"; IconFilename: "{app}\idledeck.ico"
Name: "{autodesktop}\IdleDeck"; Filename: "{app}\{#MyAppExeName}"; IconFilename: "{app}\idledeck.ico"; Tasks: desktopicon
Name: "{autoprograms}\Uninstall IdleDeck"; Filename: "{uninstallexe}"

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "IdleDeck"; ValueData: """{app}\{#MyAppExeName}"""; Flags: uninsdeletevalue; Tasks: autostart

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "Jalankan IdleDeck Desktop sekarang"; Flags: nowait postinstall
