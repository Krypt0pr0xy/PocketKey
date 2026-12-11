package app.pocketkey.platform

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Plattformfunktionen, die die gemeinsame Oberfläche braucht. Android, PC und iOS liefern je eine Implementierung.
 * Alles ist optional: was eine Plattform nicht kann, meldet sie über die can*-Eigenschaften.
 */
interface PlatformServices {
    /** "Android", "Windows", "Linux", "iOS". */
    val platform: String
    val versionName: String

    /** Text in die Zwischenablage; [sensitive] = als vertraulich markieren (nicht in Verlauf/Vorschau). */
    fun copy(text: String, sensitive: Boolean)
    /** Zwischenablage leeren, falls sie noch [text] enthält. */
    fun clearClipboardIf(text: String)

    fun openUrl(url: String)

    // ---- Biometrie (Fingerabdruck / Gesicht) ----
    val canBiometric: Boolean get() = false
    /** Tresorschlüssel hardwaregeschützt speichern (fragt nach Fingerabdruck). */
    suspend fun biometricEnroll(masterKey: ByteArray): Boolean = false
    /** Tresorschlüssel nach Fingerabdruck zurückgeben, null bei Abbruch/ungültig. */
    suspend fun biometricUnlock(): ByteArray? = null
    fun biometricClear() {}
    fun biometricEnrolled(): Boolean = false

    // ---- Dateien ----
    /** Textdatei wählen und lesen (Import), null bei Abbruch. */
    suspend fun openTextFile(): String? = null
    /** Datei speichern (Export). true bei Erfolg. */
    suspend fun saveFile(suggestedName: String, bytes: ByteArray): Boolean = false

    // ---- QR-Code ----
    val canScanQr: Boolean get() = false
    suspend fun scanQr(): String? = null
    /** QR-Code als Pixelmatrix (true = dunkel), null wenn nicht unterstützt. */
    fun qrMatrix(text: String): Array<BooleanArray>? = null

    // ---- Browser-Addon (nur PC) ----
    val canBrowserAddon: Boolean get() = false
    /** Anbindung ein-/ausschalten; liefert Fehlermeldung oder null. */
    fun setBrowserAddon(on: Boolean): String? = null
    fun browserClientCount(): Int = 0
    fun removeBrowserClients() {}

    /** Bildschirmfotos verhindern (Android FLAG_SECURE). */
    fun setSecureScreen(on: Boolean) {}
}

val LocalServices = staticCompositionLocalOf<PlatformServices> { error("PlatformServices fehlen") }
