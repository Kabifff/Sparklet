; SPDX-License-Identifier: GPL-3.0-or-later
; Inno Setup 6 installer script for Sparklet Windows 11 Edition

#ifndef SparkletVersion
  #define SparkletVersion "0.8.0"
#endif

[Setup]
AppId={{8F9D4A61-3C27-4E5F-9B61-2D1A7E90C418}
AppName=Sparklet
AppVersion={#SparkletVersion}
AppVerName=Sparklet {#SparkletVersion}
AppPublisher=Kabifff (GPL-3.0 Open Source)
AppPublisherURL=https://github.com/Kabifff/Sparklet
AppSupportURL=https://github.com/Kabifff/Sparklet/issues
AppUpdatesURL=https://github.com/Kabifff/Sparklet/releases
DefaultDirName={autopf}\Sparklet
DefaultGroupName=Sparklet
AllowNoIcons=yes
LicenseFile=..\..\LICENSE
OutputDir=..\dist
OutputBaseFilename=Sparklet-Windows-Setup
SetupIconFile=..\assets\sparklet.ico
UninstallDisplayIcon={app}\Sparklet.exe
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.19041
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ChangesAssociations=yes

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked
Name: "registeruri"; Description: "Register sparklet:// deep-link protocol for sharing firmware profiles"; GroupDescription: "Windows Integration:"

[Files]
Source: "..\dist\installed_stage\Sparklet\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "..\..\docs\SPARKLET_HELP.md"; DestDir: "{app}\docs"; Flags: ignoreversion
Source: "..\..\LICENSE"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\Sparklet"; Filename: "{app}\Sparklet.exe"; Comment: "1950s Observatory ESP32 Flasher & Field Lab"
Name: "{group}\Uninstall Sparklet"; Filename: "{uninstallexe}"
Name: "{autodesktop}\Sparklet"; Filename: "{app}\Sparklet.exe"; Tasks: desktopicon; Comment: "1950s Observatory ESP32 Flasher & Field Lab"

[Registry]
Root: HKA; Subkey: "Software\Classes\sparklet"; ValueType: string; ValueName: ""; ValueData: "URL:Sparklet Firmware Profile"; Flags: uninsdeletekey; Tasks: registeruri
Root: HKA; Subkey: "Software\Classes\sparklet"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""; Tasks: registeruri
Root: HKA; Subkey: "Software\Classes\sparklet\DefaultIcon"; ValueType: string; ValueName: ""; ValueData: """{app}\Sparklet.exe"",0"; Tasks: registeruri
Root: HKA; Subkey: "Software\Classes\sparklet\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\Sparklet.exe"" ""%1"""; Tasks: registeruri

[Run]
Filename: "{app}\Sparklet.exe"; Description: "{cm:LaunchProgram,Sparklet}"; Flags: nowait postinstall skipifsilent
