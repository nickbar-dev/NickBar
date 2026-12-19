; NickBar Desktop — instalador oficial para Windows x64.
; Inno Setup 6.6 ou superior.
; A pasta NickBar-Instalador deve ficar na raiz do projeto (ao lado de desktop).
; Mantenha o AppId nas futuras releases para atualizar a mesma instalacao.

#define MyAppName "NickBar"
#define MyAppVersion "0.1.0"
#define MyAppExeName "NickBar.exe"
#define MyAppURL "https://nickbar-dev.github.io/"
#define MySource "..\desktop\build\compose\binaries\main\app\NickBar"

[Setup]
AppId={{38827662-0603-4BA8-92EC-5499EA85B0CF}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} Desktop {#MyAppVersion}
AppPublisher=NickBar
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
AppUpdatesURL={#MyAppURL}
DefaultDirName={localappdata}\Programs\NickBar
DefaultGroupName=NickBar
DisableProgramGroupPage=yes
DisableWelcomePage=no
DisableDirPage=no
PrivilegesRequired=lowest
ArchitecturesAllowed=x64os
ArchitecturesInstallIn64BitMode=x64os
MinVersion=10.0
UninstallDisplayIcon={app}\{#MyAppExeName}
OutputDir=output
OutputBaseFilename=NickBar-Desktop-{#MyAppVersion}-Windows-x64-Setup
SetupIconFile=assets\setup.ico
Compression=lzma2
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
WizardStyle=modern dark
WizardImageFile=assets\wizard-side.png
WizardImageBackColor=$211419
WizardSmallImageFile=assets\wizard-small.png
WizardSmallImageBackColor=$211419
WizardSizePercent=120
ShowLanguageDialog=yes
LanguageDetectionMethod=uilanguage

[Languages]
Name: "en"; MessagesFile: "compiler:Default.isl"
Name: "pt"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
Name: "es"; MessagesFile: "compiler:Languages\Spanish.isl"
Name: "fr"; MessagesFile: "compiler:Languages\French.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:NickBarDesktopIcon}"; Flags: unchecked

[Files]
Source: "{#MySource}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\NickBar"; Filename: "{app}\{#MyAppExeName}"; WorkingDir: "{app}"
Name: "{autodesktop}\NickBar"; Filename: "{app}\{#MyAppExeName}"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:NickBarLaunch}"; WorkingDir: "{app}"; Flags: nowait postinstall skipifsilent

[Messages]
en.WelcomeLabel1=Welcome to NickBar
en.WelcomeLabel2=Your music player, now on desktop.%n%nSetup will install NickBar {#MyAppVersion} on your computer.
pt.WelcomeLabel1=Bem-vindo ao NickBar
pt.WelcomeLabel2=Seu reprodutor de músicas, agora no desktop.%n%nO assistente instalará o NickBar {#MyAppVersion} no seu computador.
es.WelcomeLabel1=Te damos la bienvenida a NickBar
es.WelcomeLabel2=Tu reproductor de música, ahora en el escritorio.%n%nEl asistente instalará NickBar {#MyAppVersion} en tu ordenador.
fr.WelcomeLabel1=Bienvenue dans NickBar
fr.WelcomeLabel2=Votre lecteur de musique, maintenant sur ordinateur.%n%nL’assistant installera NickBar {#MyAppVersion} sur votre ordinateur.

[CustomMessages]
en.NickBarDesktopIcon=Create a desktop shortcut
pt.NickBarDesktopIcon=Criar um atalho na área de trabalho
es.NickBarDesktopIcon=Crear un acceso directo en el escritorio
fr.NickBarDesktopIcon=Créer un raccourci sur le bureau
en.NickBarLaunch=Open NickBar
pt.NickBarLaunch=Abrir o NickBar
es.NickBarLaunch=Abrir NickBar
fr.NickBarLaunch=Ouvrir NickBar
