# PocketKey – Sicherheitskonzept

## Ziele
1. Ohne Master-Passwort (oder Wiederherstellungsschlüssel) sind Tresordatei, Sicherungen und Sync-Verkehr wertlos, auch gegen einen späteren Quantencomputer („harvest now, decrypt later“).
2. Kein Server, kein Konto, keine Telemetrie. Daten verlassen das Gerät nur zu eigenen, gekoppelten Geräten.
3. Mindestens das Niveau von KeePass (KDBX 4), in einigen Punkten darüber.

## Kryptografie
| Zweck | Verfahren |
|---|---|
| Passwort → Schlüssel | **Argon2id**: 128 MiB, 3 Durchläufe, 4 Lanes (Stufen „hoch“/„sehr hoch“ bis 1 GiB). Beim Öffnen wird nichts unter 64 MiB / t=2 akzeptiert (Schutz vor Herabstufung). |
| Verschlüsselung | **XChaCha20-Poly1305** (256-Bit-Schlüssel, 192-Bit-Zufallsnonce, AEAD) |
| Schlüsselableitung | HKDF-SHA256 |
| Sync-Schlüsselaustausch | **X25519 + ML-KEM-768 (FIPS 203)**, hybrid: sicher, solange eines der beiden Verfahren hält |
| Updates | Ed25519-signierte `version.json` plus SHA-256 der Pakete |

Symmetrische 256-Bit-Verfahren gelten auch gegen Quantenrechner als sicher (Grover halbiert die Sicherheit nur auf 128 Bit). Öffentliche Schlüsselverfahren werden nur beim Sync verwendet, und dort hybrid mit ML-KEM.

Implementierung: Auf Android und PC läuft BouncyCastle 1.82. Auf iOS läuft eine eigene Kotlin-Implementierung. Beide werden gegen RFC-/FIPS-Testvektoren und gegeneinander getestet (`shared/src/desktopTest`). Vergleiche von Geheimnissen laufen in konstanter Zeit. Die ML-KEM-Entkapselung nutzt implizite Ablehnung.

## Tresoraufbau
- Zufälliger 256-Bit-**Tresorschlüssel (MK)**. Er wird in „Schlüsselfächern“ gespeichert, die mit dem per Argon2id abgeleiteten Passwortschlüssel (und optional mit dem Wiederherstellungsschlüssel) verschlüsselt sind. Beim Ändern des Passworts muss deshalb nicht der ganze Tresor neu verschlüsselt werden.
- Jeder Eintrag ist einzeln mit einem aus dem MK abgeleiteten Schlüssel verschlüsselt. Die Eintrags-ID dient als zusätzliche Authentifizierung (AAD), damit sich Einträge nicht vertauschen lassen.
- Die gesamte Liste ist zusätzlich verschlüsselt und an die Schlüsselfächer gebunden. Titel, URLs, Anzahl und Ordner sind daher nicht lesbar, und Manipulationen fallen auf.
- Speicherung atomar (temporäre Datei und Umbenennung) mit Sicherungskopie. Unter Linux gelten die Dateirechte 0600, unter iOS NSFileProtectionComplete, unter Android noBackupFilesDir (kein Cloud-Backup).

## Sync und Kopplung
- **Kopplung:** Das alte Gerät zeigt einen 120-Bit-Code (als QR oder zum Abtippen), der gemeinsam mit X25519 + ML-KEM in den Kanalschlüssel eingeht. Der Code selbst geht nie über das Netz. Höchstens 5 Versuche, gültig 5 Minuten. Übertragen werden nur die Schlüsselfächer. Das neue Gerät braucht zusätzlich das Master-Passwort.
- **Abgleich:** UDP-Ankündigungen sind mit dem Sync-Schlüssel verschlüsselt, Fremde sehen nur Zufallsbytes. Die Verbindung nutzt einen hybriden Handshake, bei dem beide Seiten nachweisen, dass sie den Tresorschlüssel kennen. Danach läuft ein ChaCha20-Poly1305-Kanal mit Zähler-Nonces (schützt vor Wiederholung). Die Einträge sind zusätzlich Ende-zu-Ende verschlüsselt.
- Angenommen werden nur private, lokale Adressen oder ausdrücklich eingetragene feste Adressen (z. B. Tailscale). Fehlversuche führen zu einer Sperre. Sync läuft nur bei entsperrtem Tresor und sichtbarer App.

## Browser-Addon (PC)
- Standardmässig **aus**. Einschalten in den Einstellungen der PC-App.
- Weg: Addon ⇄ Native Messaging (der Browser startet den Host nur für die feste Addon-ID) ⇄ Host ⇄ App über TCP **nur auf 127.0.0.1**. Die App verlangt dafür ein 256-Bit-Token, das in einer nur für den Benutzer lesbaren Datei liegt.
- Jedes Addon muss in der App **einmal bestätigt** werden; App und Addon zeigen dazu denselben Prüfcode. Danach weist sich das Addon mit einem 256-Bit-Schlüssel aus. Die App speichert davon nur den SHA-256-Wert. *Alle trennen* widerruft alle Addons.
- Antworten gibt es nur bei entsperrtem Tresor. Die Liste enthält keine Passwörter. Ein Passwort wird nur für einen Eintrag geliefert, dessen gespeicherte Adresse zur Seite passt: gleicher Host oder Subdomain, kein Wechsel von https auf http, gleicher Port, keine Erweiterung auf öffentliche Endungen oder IP-Adressen.
- Ausgefüllt wird nur auf **Klick**, nie automatisch, nur im Hauptframe (keine eingebetteten Fremdseiten) und nur, wenn die Seite beim Ausfüllen noch dieselbe Herkunft hat.
- Restrisiko: Schadsoftware unter demselben Benutzerkonto kann das Token lesen; bei entsperrtem Tresor kann sie dann wie das Addon fragen. Das gilt ebenso für KeePassXC-Browser, und solche Schadsoftware könnte ohnehin Tastatureingaben mitlesen.

## Vergleich mit KeePass (KDBX 4)
| | KeePass | PocketKey |
|---|---|---|
| KDF | Argon2d/id (Standard 64 MiB) | Argon2id, 128 MiB Standard, Untergrenze erzwungen |
| Verschlüsselung | AES-256-CBC / ChaCha20 + HMAC | XChaCha20-Poly1305 (AEAD), zusätzlich pro Eintrag |
| Post-Quanten-Sync | – (Sync über Cloud-Dateien) | X25519 + ML-KEM-768, ohne Cloud |
| Biometrie | Plugins | Keystore/Keychain, ungültig bei neuem Fingerabdruck |
| Updates | – | Ed25519-signiert |

## Restrisiken (offen benannt)
- Ein **kompromittiertes, entsperrtes Gerät** (Schadsoftware, Root) kann alles lesen. Das gilt für jeden Passwort-Manager.
- Ein **verlorenes gekoppeltes Gerät** kennt den Tresorschlüssel (geschützt durch dessen Sperre und Master-Passwort). Abhilfe: *Einstellungen → Tresorschlüssel erneuern*. Dabei entstehen ein neuer Schlüssel und eine neue Tresor-ID, alles wird neu verschlüsselt, und Kopplungen, alte Sicherungen sowie der Wiederherstellungsschlüssel werden ungültig. Was das Gerät **vorher** schon gespeichert hatte, bleibt für einen Angreifer mit dem Master-Passwort lesbar. Deshalb danach auch die wichtigsten Passwörter ändern.
- Auf der JVM lassen sich Strings (z. B. angezeigte Passwörter) nicht zuverlässig aus dem Speicher löschen. Schlüssel liegen als Byte-Arrays vor und werden beim Sperren überschrieben.
- Ein Angreifer im selben Netz kann eine laufende Kopplungseinladung durch Fehlversuche verbrauchen (nur Störung, kein Datenabfluss).
- Die Stärke hängt am Master-Passwort: empfohlen ist eine Passphrase mit mindestens 5 Wörtern (der Generator hilft).
