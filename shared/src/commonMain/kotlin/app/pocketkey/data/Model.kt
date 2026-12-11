package app.pocketkey.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val JsonCfg = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

enum class EntryType(val label: String) { LOGIN("Login"), NOTE("Sichere Notiz"), CARD("Karte"), IDENTITY("Identität"), WIFI("WLAN") }

@Serializable
data class Field(val name: String, val value: String, val hidden: Boolean = false)

@Serializable
data class PwHistory(val password: String, val changed: Long)

/**
 * Inhalt eines Eintrags. Liegt nur verschlüsselt auf der Festplatte und im Netz ([Record.blob]);
 * entschlüsselt wird er erst beim Öffnen.
 */
@Serializable
data class Entry(
    val type: EntryType = EntryType.LOGIN,
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val urls: List<String> = emptyList(),
    /** otpauth://-URI oder Base32-Geheimnis. */
    val totp: String = "",
    val notes: String = "",
    val fields: List<Field> = emptyList(),
    val tags: List<String> = emptyList(),
    val folder: String = "",
    val favorite: Boolean = false,
    val history: List<PwHistory> = emptyList(),
    val created: Long = 0,
    val modified: Long = 0,
    /** Im Papierkorb seit (0 = nicht gelöscht). */
    val trashed: Long = 0,
)

/**
 * Gespeicherter und synchronisierter Datensatz. [blob] = XChaCha20-Poly1305(Eintragsschlüssel, Entry-JSON, AAD = id).
 * [vv] ist der Versionsvektor (Gerät -> Zähler): erkennt neuere Fassungen und gleichzeitige Änderungen.
 * Endgültig gelöschte Einträge bleiben als Grabstein ([deleted], leerer Blob), damit Löschungen verteilt werden.
 */
@Serializable
data class Record(
    val id: String,
    val vv: Map<String, Long> = emptyMap(),
    val modified: Long = 0,
    val deleted: Boolean = false,
    val blob: String = "",
)

/** Angezeigte Übersicht eines Eintrags (ohne Passwort/Geheimnisse), nur im Speicher solange entsperrt. */
data class Overview(
    val id: String,
    val type: EntryType,
    val title: String,
    val username: String,
    val url: String,
    val tags: List<String>,
    val folder: String,
    val favorite: Boolean,
    val hasTotp: Boolean,
    val trashed: Long,
    val modified: Long,
    /** Passwort-Fingerabdruck (HMAC, nur im Speicher) für die Prüfung auf doppelte Passwörter. */
    val pwTag: String,
    val pwScore: Int,
)

enum class Order { EQUAL, BEFORE, AFTER, CONCURRENT }

fun compareVv(a: Map<String, Long>, b: Map<String, Long>): Order {
    var less = false; var more = false
    for (k in a.keys + b.keys) {
        val x = a[k] ?: 0; val y = b[k] ?: 0
        if (x < y) less = true
        if (x > y) more = true
    }
    return when {
        less && more -> Order.CONCURRENT
        less -> Order.BEFORE
        more -> Order.AFTER
        else -> Order.EQUAL
    }
}

fun mergeVv(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> =
    (a.keys + b.keys).associateWith { maxOf(a[it] ?: 0, b[it] ?: 0) }

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Hell"), DARK("Dunkel") }

enum class ThemeStyle(val label: String) { KONTRAST("Kontrast"), FEUILLETON("Feuilleton"), MAGAZIN("Magazin"), TERMINAL("Terminal") }

@Serializable
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val style: ThemeStyle = ThemeStyle.KONTRAST,
    val syncEnabled: Boolean = true,
    val textScale: Float = 1f,
    /** Automatisch sperren nach Sekunden ohne Bedienung (0 = nie). */
    val lockAfterSec: Int = 300,
    /** Sperren, sobald die App in den Hintergrund geht (Handy) bzw. minimiert wird. */
    val lockOnBackground: Boolean = true,
    /** Zwischenablage nach Sekunden leeren (0 = nie). */
    val clipboardClearSec: Int = 30,
    /** Bildschirmfotos/Bildschirmaufnahmen der App verhindern (Android). */
    val blockScreenshots: Boolean = true,
    /** Entsperren per Fingerabdruck/Gesicht (nur auf diesem Gerät gespeichert). */
    val biometric: Boolean = false,
    /** Feste Adressen anderer eigener Geräte ("192.168.1.20" oder "host:48241"). */
    val manualPeers: List<String> = emptyList(),
    val sidebarCollapsed: Boolean = false,
    val autoUpdate: Boolean = true,
    /** Browser-Addon darf sich verbinden (nur PC). */
    val browserAddon: Boolean = false,
    /** Passwortgenerator: zuletzt verwendete Einstellungen. */
    val gen: GenOptions = GenOptions(),
)

@Serializable
data class GenOptions(
    val passphrase: Boolean = false,
    val length: Int = 20,
    val lower: Boolean = true,
    val upper: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val noAmbiguous: Boolean = true,
    val words: Int = 6,
    val separator: String = "-",
    val capitalize: Boolean = true,
    val addNumber: Boolean = true,
)

@Serializable
data class DeviceInfo(val id: String, val name: String)

/** Ein anderes Gerät derselben Person. */
@Serializable
data class Peer(
    val id: String,
    val name: String = "",
    val lastSeen: Long = 0,
    val lastSync: Long = 0,
    val address: String = "",
    val platform: String = "",
)
