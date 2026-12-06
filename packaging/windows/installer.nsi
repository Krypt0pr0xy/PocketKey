; PocketKey – Windows-Installer (pro Benutzer, keine Administratorrechte nötig)
; Wird von scripts/publish.sh mit makensis gebaut: -DVERSION=… -DSRC=<Ordner> -DOUT=<Setup.exe>
Unicode true
SetCompressor /SOLID lzma
!include "MUI2.nsh"

Name "PocketKey"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\PocketKey"
RequestExecutionLevel user
BrandingText "PocketKey ${VERSION}"
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "PocketKey"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "FileDescription" "PocketKey Installer"
VIAddVersionKey "LegalCopyright" "PocketKey"

!define MUI_ICON "${SRC}\pocketkey.ico"
!define MUI_UNICON "${SRC}\pocketkey.ico"
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_FUNCTION StartApp
!define MUI_FINISHPAGE_RUN_TEXT "PocketKey jetzt starten"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"

Function StartApp
  ExecShell "" "$SMPROGRAMS\PocketKey.lnk"
FunctionEnd

!define UNINST "Software\Microsoft\Windows\CurrentVersion\Uninstall\PocketKey"

Section "PocketKey"
  ; laufende Instanz beenden (sonst ist die JAR gesperrt)
  nsExec::Exec 'taskkill /F /IM javaw.exe /FI "WINDOWTITLE eq PocketKey"'
  SetOutPath "$INSTDIR"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\lib"
  File /r "${SRC}\*"
  WriteUninstaller "$INSTDIR\Deinstallieren.exe"
  CreateShortCut "$SMPROGRAMS\PocketKey.lnk" "$INSTDIR\runtime\bin\javaw.exe" '-jar "$INSTDIR\lib\PocketKey.jar"' "$INSTDIR\pocketkey.ico" 0
  CreateShortCut "$DESKTOP\PocketKey.lnk" "$INSTDIR\runtime\bin\javaw.exe" '-jar "$INSTDIR\lib\PocketKey.jar"' "$INSTDIR\pocketkey.ico" 0
  WriteRegStr HKCU "${UNINST}" "DisplayName" "PocketKey"
  WriteRegStr HKCU "${UNINST}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNINST}" "Publisher" "PocketKey"
  WriteRegStr HKCU "${UNINST}" "DisplayIcon" "$INSTDIR\pocketkey.ico"
  WriteRegStr HKCU "${UNINST}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINST}" "UninstallString" '"$INSTDIR\Deinstallieren.exe"'
  WriteRegDWORD HKCU "${UNINST}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINST}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$SMPROGRAMS\PocketKey.lnk"
  Delete "$DESKTOP\PocketKey.lnk"
  RMDir /r "$INSTDIR"
  DeleteRegKey HKCU "${UNINST}"
  ; Tresor und Einstellungen (%APPDATA%\PocketKey) bleiben erhalten
SectionEnd
