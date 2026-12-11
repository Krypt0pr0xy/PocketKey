#!/usr/bin/env bash
# Baut Android-APK und PC-Versionen (Windows/Linux) und legt sie auf den Branch "apk"
# (ein einziger Commit, wird jedes Mal ersetzt). Download am Handy:
#   https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.apk
# version.json dort liest die Update-Funktion beider Apps.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO=https://github.com/Krypt0pr0xy/PocketKey/raw/apk
BUILD_ID=$(date +%s)
./gradlew -q :app:assembleRelease :desktop:jarLinux :desktop:jarWindows -PbuildId="$BUILD_ID"
APK=app/build/outputs/apk/release/app-release.apk
VER=$(grep -oP '^pkVersionName=\K.+' gradle.properties)
CODE=$(grep -oP '^pkVersionCode=\K[0-9]+' gradle.properties)
REV=$(git rev-parse --short HEAD)

# Schlanke Java-Laufzeiten per jlink (Windows aus den jmods des Temurin-JDK, gleiche Version wie hier)
JDK_CACHE="$HOME/.cache/pocketnote-jdk"
HOST_VER=$(java -version 2>&1 | grep -oP 'version "\K[^"]+')
WIN_JDK=$(ls -d "$JDK_CACHE"/jdk-"$HOST_VER"* 2>/dev/null | head -1 || true)
if [ -z "$WIN_JDK" ]; then
  # jlink braucht jmods derselben Version wie das lokale JDK
  mkdir -p "$JDK_CACHE"
  curl -sfL -o "$JDK_CACHE/w.zip" "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse"
  (cd "$JDK_CACHE" && unzip -q -o w.zip && rm w.zip)
  WIN_JDK=$(ls -d "$JDK_CACHE"/jdk-"$HOST_VER"* 2>/dev/null | head -1 || true)
  [ -n "$WIN_JDK" ] || { echo "Windows-JDK passt nicht zu Java $HOST_VER"; exit 1; }
fi
# Linux: Temurin-JDK (mit AWT/X11); das System-JDK auf dem Build-Server ist headless
LIN_JDK=$(ls -d "$JDK_CACHE"/linux/jdk-"$HOST_VER"* 2>/dev/null | head -1 || true)
if [ -z "$LIN_JDK" ]; then
  mkdir -p "$JDK_CACHE/linux"
  curl -sfL -o "$JDK_CACHE/linux/l.tgz" "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse"
  (cd "$JDK_CACHE/linux" && tar xzf l.tgz && rm l.tgz)
  LIN_JDK=$(ls -d "$JDK_CACHE"/linux/jdk-"$HOST_VER"* 2>/dev/null | head -1 || true)
  [ -n "$LIN_JDK" ] || { echo "Linux-JDK passt nicht zu Java $HOST_VER"; exit 1; }
fi
MODS=java.base,java.desktop,java.logging,java.naming,java.sql,java.management,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.accessibility,java.net.http,jdk.localedata
JL="--add-modules $MODS --include-locales=de,en --strip-debug --no-header-files --no-man-pages --compress=zip-9"

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
OUT="$TMP/apk"; mkdir -p "$OUT"
cp "$APK" "$OUT/PocketKey.apk"
cp desktop/build/dist/PocketKey-linux.jar desktop/build/dist/PocketKey-windows.jar "$OUT/"
# Browser-Addon (Brave/Chrome/Edge) als ZIP zum Entpacken und "Entpackte Erweiterung laden"
python3 -c "import shutil,sys; shutil.make_archive(sys.argv[1], 'zip', 'browser')" "$OUT/PocketKey-Browser"

for os in windows linux; do
  P="$TMP/pkg-$os/PocketKey"; mkdir -p "$P/lib"
  if [ $os = windows ]; then jlink --module-path "$WIN_JDK/jmods" $JL --output "$P/runtime"; cp packaging/pocketkey.ico "$P/"
  else "$LIN_JDK/bin/jlink" --module-path "$LIN_JDK/jmods" $JL --output "$P/runtime"; cp packaging/PocketKey.sh packaging/install.sh "$P/"; fi
  # Laufzeit muss eine Oberfläche haben (das System-JDK hier ist "headless")
  if [ $os = linux ]; then [ -f "$P/runtime/lib/libawt_xawt.so" ] || { echo "Linux-Laufzeit ohne AWT" >&2; exit 1; }; fi
  cp desktop/build/dist/PocketKey-$os.jar "$P/lib/PocketKey.jar"
  [ $os = linux ] && cp packaging/LIESMICH.txt "$P/"
  cp docs/icon.png "$P/pocketkey.png"
done

# Windows: Setup.exe (NSIS, pro Benutzer, Startmenü + Desktop, Deinstallation in den Windows-Einstellungen)
makensis -V2 -DVERSION="$VER" -DSRC="$TMP/pkg-windows/PocketKey" -DOUT="$OUT/PocketKey-Setup.exe" packaging/windows/installer.nsi

# Linux: .deb (Debian/Ubuntu/Mint) + portables tar.gz
D="$TMP/deb"; mkdir -p "$D/DEBIAN" "$D/opt/pocketkey" "$D/usr/bin" "$D/usr/share/applications" "$D/usr/share/icons/hicolor/256x256/apps"
cp -r "$TMP/pkg-linux/PocketKey/runtime" "$TMP/pkg-linux/PocketKey/lib" "$D/opt/pocketkey/"
cp docs/icon.png "$D/usr/share/icons/hicolor/256x256/apps/pocketkey.png"
printf '#!/bin/sh\nexec /opt/pocketkey/runtime/bin/java -jar /opt/pocketkey/lib/PocketKey.jar "$@"\n' > "$D/usr/bin/pocketkey"; chmod 755 "$D/usr/bin/pocketkey"
printf '[Desktop Entry]\nType=Application\nName=PocketKey\nComment=Passwort-Manager, lokal und post-quanten-sicher\nExec=pocketkey\nIcon=pocketkey\nCategories=Utility;Security;\nTerminal=false\nStartupWMClass=app-pocketkey-desktop-MainKt\n' > "$D/usr/share/applications/pocketkey.desktop"
printf 'Package: pocketkey\nVersion: %s\nArchitecture: amd64\nMaintainer: PocketKey <apk@localhost>\nSection: utils\nPriority: optional\nDescription: Post-quanten-sicherer Passwort-Manager\n Verschlüsselter Tresor (Argon2id, XChaCha20-Poly1305), Sync im lokalen Netz mit X25519 + ML-KEM-768, ohne Server.\n' "$VER" > "$D/DEBIAN/control"
dpkg-deb --root-owner-group -Zxz --build "$D" "$OUT/PocketKey.deb" >/dev/null
(cd "$TMP/pkg-linux" && tar -czf "$OUT/PocketKey-Linux.tar.gz" PocketKey)

sha() { sha256sum "$1" | cut -d' ' -f1; }
cat > "$OUT/version.json" <<EOJ
{"versionCode":$CODE,"buildId":$BUILD_ID,"versionName":"$VER","commit":"$REV","sha256":"$(sha "$OUT/PocketKey.apk")","url":"$REPO/PocketKey.apk",
 "desktop":{"windows":{"url":"$REPO/PocketKey-windows.jar","sha256":"$(sha "$OUT/PocketKey-windows.jar")"},
            "linux":{"url":"$REPO/PocketKey-linux.jar","sha256":"$(sha "$OUT/PocketKey-linux.jar")"}}}
EOJ
# Ed25519-Signatur (Apps installieren nur signierte Updates)
SIGKEY=keystore/update-ed25519.pem
[ -f "$SIGKEY" ] || { echo "Signaturschlüssel $SIGKEY fehlt" >&2; exit 1; }
openssl pkeyutl -sign -inkey "$SIGKEY" -rawin -in "$OUT/version.json" | base64 -w0 > "$OUT/version.sig"
openssl pkeyutl -verify -pubin -inkey <(openssl pkey -in "$SIGKEY" -pubout) -rawin -in "$OUT/version.json" -sigfile <(base64 -d "$OUT/version.sig") >/dev/null
printf 'PocketKey %s (Commit %s)\n\n- Android: %s/PocketKey.apk\n- Windows: %s/PocketKey-Setup.exe\n- Linux (Debian/Ubuntu): %s/PocketKey.deb\n- Linux (andere): %s/PocketKey-Linux.tar.gz\n- Browser-Addon: %s/PocketKey-Browser.zip\n' "$VER" "$REV" "$REPO" "$REPO" "$REPO" "$REPO" "$REPO" > "$OUT/README.md"
ls -la "$OUT"
git -C "$OUT" init -q -b apk
git -C "$OUT" add -A
git -C "$OUT" -c user.name="PocketKey" -c user.email="apk@localhost" commit -qm "Release $VER ($REV)"
git fetch -q "$OUT" apk
git push -qf origin FETCH_HEAD:refs/heads/apk
echo "$REPO/PocketKey.apk"
