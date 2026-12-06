package app.pocketkey.platform

/** Aktuelle Zeit in Millisekunden seit 1970. */
expect fun nowMillis(): Long

/** Sperre für gemeinsam genutzte Daten (Sync-Threads + Oberfläche). */
expect class Lock() {
    fun lock()
    fun unlock()
}

inline fun <T> Lock.withLock(block: () -> T): T {
    lock()
    try { return block() } finally { unlock() }
}

/** Gerätename (z. B. "Pixel 8", "DESKTOP-1234", "iPhone"). */
expect fun defaultDeviceName(): String

/** Hintergrund-Thread starten (Sync: blockierende Sockets). */
expect fun startThread(name: String, block: () -> Unit)

/** Datei nur für den Benutzer zugänglich machen (Unix 0600; iOS: Datenschutzklasse "Complete"). */
expect fun protectFile(path: String)

/** Abstand der lokalen Zeitzone zu UTC in Minuten zum Zeitpunkt [ms]. */
expect fun tzOffsetMinutes(ms: Long): Int
