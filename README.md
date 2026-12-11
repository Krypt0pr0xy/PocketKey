<p align="center">
  <img src="docs/icon.png" width="96" alt="PocketKey-Icon">
</p>

<h1 align="center">PocketKey</h1>

<p align="center">
  <b>Post-quanten-sicherer Passwort-Manager für Handy und PC.</b><br>
  Keine Cloud, kein Konto: Dein Tresor bleibt verschlüsselt auf deinen eigenen Geräten.
</p>

<p align="center">
  <a href="https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.apk"><img src="https://img.shields.io/badge/Download-APK-2EA66F?style=for-the-badge&logo=android&logoColor=white" alt="APK herunterladen"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketKey/raw/ios/PocketKey.ipa"><img src="https://img.shields.io/badge/Download-iOS-000000?style=for-the-badge&logo=apple&logoColor=white" alt="iOS herunterladen"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey-Setup.exe"><img src="https://img.shields.io/badge/Download-Windows-0078D4?style=for-the-badge&logo=windows&logoColor=white" alt="Windows herunterladen"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.deb"><img src="https://img.shields.io/badge/Download-Linux-FCC624?style=for-the-badge&logo=linux&logoColor=black" alt="Linux herunterladen"></a>
  <a href="https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey-Browser.zip"><img src="https://img.shields.io/badge/Browser--Addon-Brave%20%7C%20Chrome%20%7C%20Edge-FB542B?style=for-the-badge&logo=brave&logoColor=white" alt="Browser-Addon herunterladen"></a>
</p>
<p align="center">
  <img src="https://img.shields.io/badge/ML--KEM--768-post--quanten--sicher-7F52FF?style=for-the-badge" alt="ML-KEM-768">
  <img src="https://img.shields.io/badge/Argon2id-XChaCha20--Poly1305-3D5CFF?style=for-the-badge" alt="Argon2id und XChaCha20-Poly1305">
  <img src="https://img.shields.io/badge/Kotlin-Compose%20Multiplatform-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin">
</p>

<p align="center">
  <img src="docs/screens.png" alt="Tresor, Eintrag mit Zwei-Faktor-Code, Generator, Gerät koppeln und Einstellungen">
</p>

## Funktionen

| | |
|---|---|
| 🔐 **Verschlüsselter Tresor** | Argon2id (128 MiB, 3 Durchläufe) und XChaCha20-Poly1305. Jeder Eintrag einzeln verschlüsselt, auch Titel und URLs sind nicht lesbar |
| ⚛️ **Post-quanten-sicher** | Geräte verbinden sich mit einem hybriden Schlüsselaustausch X25519 + ML-KEM-768 (FIPS 203): sicher, solange eines der beiden Verfahren hält |
| 🔄 **Sync wie bei PocketNote** | Direkt im WLAN zwischen deinen Geräten, ohne Server und ohne Internet. Konflikte ergeben Kopien statt Datenverlust |
| 📷 **Koppeln per QR-Code** | Auf dem neuen Gerät scannen (oder 24-stelligen Code eingeben). Der Code geht nie über das Netz, gültig 5 Minuten |
| 🗂️ **Alle Arten von Einträgen** | Logins, sichere Notizen, Karten, Identitäten, WLAN. Eigene (auch verdeckte) Felder, Ordner, Schlagwörter, Favoriten |
| ⏱️ **Zwei-Faktor-Codes** | TOTP direkt im Eintrag, mit Restzeit und Kopierknopf |
| 🎲 **Generator** | Passwörter und Passphrasen (EFF-Wortliste) aus dem System-Zufall, ohne Verzerrung, mit Stärkeanzeige |
| 🩺 **Sicherheitscheck** | Schwache und mehrfach verwendete Passwörter auf einen Blick, Passwortverlauf pro Eintrag |
| 👆 **Fingerabdruck / Face ID** | Tresorschlüssel im Android-Keystore bzw. iOS-Schlüsselbund, wird bei neu eingerichtetem Finger ungültig |
| 🔒 **Automatisch sperren** | Nach Zeit ohne Bedienung und beim Verlassen der App. Zwischenablage wird geleert, Bildschirmfotos sind blockiert |
| 🆘 **Wiederherstellung** | Wiederherstellungsschlüssel zum Ausdrucken. Gerät verloren? *Tresorschlüssel erneuern* sperrt es aus |
| 📥 **Import / Export** | CSV aus KeePass, Bitwarden, Chrome usw., verschlüsselte Sicherung, CSV-Export |
| 🎨 **4 Designs** | Kontrast, Feuilleton, Magazin, Terminal, jeweils hell und dunkel, gleich wie in allen Pocket-Apps |
| 🧩 **Browser-Addon** | Brave, Chrome, Edge: Logins mit einem Klick ausfüllen, nur auf passenden Seiten und nur bei entsperrtem Tresor |
| ⬆️ **Signierte Updates** | Die App installiert nur Updates mit gültiger Ed25519-Signatur |

## Sicherheit

| | KeePass (KDBX 4) | PocketKey |
|---|---|---|
| Schlüsselableitung | Argon2d/id, Standard 64 MiB | Argon2id, 128 MiB Standard, Untergrenze erzwungen |
| Verschlüsselung | AES-256-CBC / ChaCha20 + HMAC | XChaCha20-Poly1305 (AEAD), zusätzlich pro Eintrag |
| Sync | über Cloud-Dateien | direkt im WLAN, X25519 + ML-KEM-768 |
| Biometrie | über Plugins | Keystore / Schlüsselbund, hardwaregebunden |
| Updates | – | Ed25519-signiert |

Vollständiges Sicherheitskonzept mit Bedrohungsmodell und offen benannten Restrisiken: [docs/SECURITY.md](docs/SECURITY.md).
Die Kryptografie wird gegen RFC- und FIPS-Testvektoren und gegen BouncyCastle getestet. Eine unabhängige Prüfung gibt es noch nicht.

## Designs

<p align="center">
  <img src="docs/themes.png" alt="Die vier Designs in hell und dunkel">
</p>

## Installation

| Gerät | So geht's |
|---|---|
| **Android** | [**PocketKey.apk**](https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.apk) herunterladen und öffnen, falls gefragt *Installation aus unbekannten Quellen* erlauben. Spätere Versionen bietet die App selbst an |
| **iPhone** | [**PocketKey.ipa**](https://github.com/Krypt0pr0xy/PocketKey/raw/ios/PocketKey.ipa) (unsigniert) mit AltStore oder Sideloadly installieren |
| **Windows** | [**PocketKey-Setup.exe**](https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey-Setup.exe) ausführen (ohne Admin-Rechte, Startmenü und Desktop) |
| **Linux** | [**PocketKey.deb**](https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.deb) für Debian/Ubuntu/Mint, sonst [PocketKey-Linux.tar.gz](https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey-Linux.tar.gz) entpacken und `PocketKey.sh` starten |

### Browser-Addon

1. In der PC-App: *Einstellungen → Browser-Addon erlauben*.
2. [**PocketKey-Browser.zip**](https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey-Browser.zip) herunterladen und entpacken.
3. In Brave `brave://extensions` öffnen (Chrome: `chrome://extensions`, Edge: `edge://extensions`), *Entwicklermodus* einschalten, *Entpackte Erweiterung laden* und den entpackten Ordner wählen. Danach den Browser neu starten.
4. Auf einer Login-Seite das PocketKey-Symbol anklicken (oder `Strg+Umschalt+L`), *Mit PocketKey verbinden* und in der App bestätigen, wenn der Prüfcode übereinstimmt.

**Zweites Gerät verbinden:** Auf dem ersten Gerät *Sync → Kopplungscode anzeigen*, auf dem neuen *Mit Tresor auf anderem Gerät verbinden*, QR-Code scannen, Master-Passwort eingeben. Beide Geräte müssen im selben Netzwerk sein (oder unter *Feste Adressen* eingetragen, z. B. über Tailscale).

## Für Entwickler

```bash
./gradlew :shared:desktopTest         # Krypto-, Tresor- und Sync-Tests (inkl. Sync über echte Sockets)
./gradlew :app:assembleRelease        # -> app/build/outputs/apk/release/app-release.apk
./gradlew :desktop:run                # PC-App starten
scripts/publish.sh                    # alles bauen, signieren und auf Branch apk veröffentlichen
```

Automatisch auf GitHub: iOS-Build mit Tests und UI-Test im iPhone-Simulator (`ios.yml`), Android-APK im Emulator inkl. Sync Handy ↔ PC (`android-e2e.yml`), Browser-Addon im echten Chromium mit App und Native-Messaging-Host (`browser-e2e.yml`).

```
app/       Android: MainActivity, Manifest
browser/   Browser-Addon (Manifest V3) für Brave, Chrome, Edge
desktop/   PC: Fenster, Einzelinstanz, Strg+L sperrt
iosApp/    iPhone: SwiftUI-Hülle, XcodeGen-Projekt, UI-Test
shared/    gemeinsamer Code (Compose Multiplatform)
  crypto/  Argon2id, XChaCha20-Poly1305, X25519, ML-KEM-768, SHA-2/3, BLAKE2b
  data/    Tresorformat, Speicher, Generator, TOTP, CSV
  sync/    Kopplung, verschlüsselter Kanal, Geräteerkennung, Abgleich
  ui/      Tresor, Eintrag, Generator, Sync, Einstellungen, Themes
```

Signierschlüssel (`keystore/`, `keystore.properties`) liegen nie im Repository.
