# PocketKey

Passwort-Manager für Android, iOS, Windows und Linux. Post-quanten-sicher, ohne Cloud und ohne Konto. Die Geräte synchronisieren sich direkt im lokalen Netz, wie bei PocketNote.

**Download**
- Android: https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.apk
- Windows: https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey-Setup.exe
- Linux: https://github.com/Krypt0pr0xy/PocketKey/raw/apk/PocketKey.deb oder `PocketKey-Linux.tar.gz`
- iOS: https://github.com/Krypt0pr0xy/PocketKey/raw/ios/PocketKey.ipa (unsigniert, per AltStore/Sideloadly; gebaut von GitHub Actions)

## Funktionen
- Logins, sichere Notizen, Karten, Identitäten und WLAN, dazu eigene (auch verdeckte) Felder, Ordner und Schlagwörter
- Zwei-Faktor-Codes (TOTP)
- Passwort- und Passphrasen-Generator (EFF-Wortliste, ohne Verzerrung)
- Prüfung auf schwache und mehrfach verwendete Passwörter, Passwortverlauf, Papierkorb (30 Tage)
- Auto-Sperre, Sperren im Hintergrund, Zwischenablage wird automatisch geleert (als vertraulich markiert), Bildschirmfotos blockiert
- Entsperren per Fingerabdruck (Android Keystore bzw. iOS Keychain, hardwaregebunden)
- Wiederherstellungsschlüssel, verschlüsselte Sicherung, CSV-Import (KeePass, Bitwarden, Chrome …) und CSV-Export
- Sync ohne Server: verschlüsselte Ankündigungen und ein hybrider Schlüsselaustausch X25519 + ML-KEM-768. Konflikte werden über Versionsvektoren erkannt und ergeben Konfliktkopien statt Datenverlust.
- Themes wie in den Pocket-Apps (Kontrast, Feuilleton, Magazin, Terminal; hell und dunkel)

Details zur Sicherheit: [docs/SECURITY.md](docs/SECURITY.md)

## Bauen
```
./gradlew :app:assembleRelease        # Android
./gradlew :desktop:run                # PC
./gradlew :shared:desktopTest         # Krypto-, Tresor- und Sync-Tests
scripts/publish.sh                    # alles bauen, signieren und auf den Branch "apk" legen
```
Signierschlüssel (`keystore/`, `keystore.properties`) liegen nie im Repository.
