#!/usr/bin/env bash
# End-to-End-Test der Release-APK im Android-Emulator (GitHub Actions):
# Tresor anlegen, Eintrag anlegen, FLAG_SECURE prüfen, Sperren im Hintergrund, wieder entsperren.
set -euo pipefail
APK=$1; OUT=$2; mkdir -p "$OUT"
python3 -c "import PIL" 2>/dev/null || python3 -m pip install -q --user pillow
PW=korrekt-pferd-batterie-42
log() { echo "== $*" | tee -a "$OUT/steps.txt"; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/u.xml > "$OUT/u.xml" 2>/dev/null || true; }
has() { dump; python3 scripts/ui.py "$OUT/u.xml" "$1" ${2:-} >/dev/null; }
# Update-Dialog (CI-Build ist älter als die veröffentlichte Version) wegklicken
dismiss() {
  for b in "Später" "Wait"; do   # Update-Dialog bzw. System-ANR-Dialog des Emulators
    if python3 scripts/ui.py "$OUT/u.xml" "$b" >/dev/null; then adb shell input tap $(python3 scripts/ui.py "$OUT/u.xml" "$b"); sleep 1; dump; fi
  done
}
waitfor() { for _ in $(seq 1 60); do has "$1" "${2:-}" && return 0; dismiss; has "$1" "${2:-}" && return 0; sleep 2; done; log "NICHT GEFUNDEN: $1"; cp "$OUT/u.xml" "$OUT/fail.xml"; adb exec-out screencap -p > "$OUT/fail.png" || true; exit 1; }
# Element suchen, notfalls nach unten scrollen
scrollto() { for _ in 1 2 3 4 5; do has "$1" "${2:-}" && return 0; dismiss; adb shell input swipe 540 1100 540 400 400; sleep 1; done; }
tap() { scrollto "$1" "${2:-}"; waitfor "$1" "${2:-}"; adb shell input tap $(python3 scripts/ui.py "$OUT/u.xml" "$1" ${2:-}); sleep 1; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" || true; }
hidekb() { sleep 1; if adb shell dumpsys input_method | grep -q "mInputShown=true"; then adb shell input keyevent 4; sleep 1; fi; }

log "Installieren"; adb install -r "$APK"
adb shell am start -n app.pocketkey/.MainActivity
tap "Neuen Tresor anlegen"
tap "Master-Passwort"; adb shell input text "$PW"; hidekb
tap "Wiederholen"; adb shell input text "$PW"; hidekb
tap "Tresor anlegen"
log "Warte auf Tresor (Argon2id 128 MiB)"; waitfor "Alle Einträge"
shot secure-list
log "Neuer Eintrag"; tap "Neuer Eintrag"; tap "Login"
tap "Titel"; adb shell input text "E2E-Bank"; hidekb
tap "Speichern"
waitfor "E2E-Bank"
log "FLAG_SECURE: Screenshot muss schwarz sein"
python3 - "$OUT/secure-list.png" <<'PY'
import os, sys
if os.path.getsize(sys.argv[1]) == 0:
    print("Screenshot vom System verweigert (FLAG_SECURE)"); sys.exit(0)
from PIL import Image
im = Image.open(sys.argv[1]).convert("L"); px = im.getextrema()
print("Helligkeit min/max:", px); sys.exit(0 if px[1] < 10 else 1)
PY
log "Im Hintergrund sperren"; adb shell input keyevent 3; sleep 3
adb shell am start -n app.pocketkey/.MainActivity
waitfor "Entsperren"
has "E2E-Bank" && { log "FEHLER: Eintrag trotz Sperre sichtbar"; exit 1; } || true
tap "Master-Passwort"; adb shell input text "$PW"; adb shell input keyevent 66
waitfor "E2E-Bank"
log "Bildschirmfotos erlauben (nur für die Sichtprüfung)"
tap "Einstellungen"
for _ in 1 2 3 4 5 6; do has "Bildschirmfotos verhindern" && break; adb shell input swipe 540 1100 540 400 400; sleep 1; done
tap "Bildschirmfotos verhindern"; sleep 1; shot settings
tap "Tresor"; sleep 1; shot list
tap "E2E-Bank"; sleep 1; shot detail
adb shell input keyevent 4; sleep 1
tap "Generator"; sleep 1; shot generator
log "OK: Phase 1 bestanden"; echo ok > "$OUT/RESULT"

# ---------- Phase 2: Handy ↔ PC (nur wenn die PC-Seite läuft, siehe HostDemo) ----------
HOST=${PK_HOST_DIR:-}
if [ -n "$HOST" ]; then
  log "Handy↔PC: warte auf Kopplungscode der PC-Seite"
  for _ in $(seq 1 450); do [ -f "$HOST/pair" ] && break; sleep 2; done
  # nur einen frischen Code nehmen (PC erneuert ihn alle ~2,5 Min.; gültig 5 Min.)
  for _ in $(seq 1 120); do [ $(( $(date +%s) - $(stat -c %Y "$HOST/pair") )) -lt 60 ] && break; sleep 2; done
  read -r CODE HPORT < "$HOST/pair"
  adb shell am force-stop app.pocketkey; sleep 2
  for _ in 1 2 3; do adb shell pm clear app.pocketkey | grep -q Success && break; sleep 3; done
  sleep 3; adb shell am start -W -n app.pocketkey/.MainActivity; sleep 3
  tap "Mit Tresor auf anderem Gerät verbinden"
  tap "Kopplungscode"; adb shell input text "$CODE"; hidekb
  tap "Adresse (optional), z. B. 192.168.1.20"; adb shell input text "10.0.2.2:$HPORT"; hidekb
  tap "Verbinden"
  log "Gekoppelt? Master-Passwort eingeben"
  tap "Master-Passwort"; adb shell input text "$PW"; adb shell input keyevent 66
  log "Warte auf Eintrag vom PC"; waitfor "Vom PC"
  tap "Neuer Eintrag"; tap "Login"
  tap "Titel"; adb shell input text "Vom%sHandy"; hidekb
  tap "Speichern"; waitfor "Vom Handy"
  log "Warte, bis der PC den Eintrag vom Handy hat"
  for _ in $(seq 1 150); do [ -f "$HOST/got" ] && break; sleep 2; done
  [ -f "$HOST/got" ] || { log "FEHLER: PC hat den Eintrag nicht erhalten"; exit 1; }
  log "OK: Handy↔PC-Sync in beide Richtungen"; echo ok > "$OUT/RESULT-sync"
fi
