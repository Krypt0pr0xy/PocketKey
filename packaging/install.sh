#!/bin/sh
# Fügt PocketKey ins Startmenü ein (nur für den aktuellen Benutzer).
D="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$HOME/.local/share/applications"
cat > "$HOME/.local/share/applications/pocketkey.desktop" <<EOD
[Desktop Entry]
Type=Application
Name=PocketKey
Comment=Passwörter, lokal und ohne Server
Exec="$D/PocketKey.sh"
Icon=$D/pocketkey.png
Categories=Office;Utility;
Terminal=false
EOD
echo "PocketKey ist jetzt im Startmenü."
