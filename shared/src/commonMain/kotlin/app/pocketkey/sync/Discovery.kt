package app.pocketkey.sync

import app.pocketkey.crypto.Crypto
import app.pocketkey.crypto.putBe64

/** Ankündigung im lokalen Netz. */
data class Announce(val deviceId: String, val port: Int, val member: Boolean, val ts: Long, val state: ByteArray, val name: String)

/**
 * UDP-Ankündigungen (wie bei PocketNote / den "Announces" in Reticulum).
 * Mitglieder verschlüsseln Geräte-ID, Port, Zeit und Datenstand mit XChaCha20-Poly1305 unter einem aus dem
 * Sync-Schlüssel abgeleiteten Schlüssel: für Fremde sind es Zufallsbytes, nicht verfolgbar. Gefälschte oder
 * wiederholte Pakete werden verworfen (Tag, streng steigende Zeit pro Gerät).
 * Im Kopplungsmodus kündigt ein Gerät zusätzlich offen Namen und Port an (mit zufälliger Kopplungs-ID).
 */
object Discovery {
    const val UDP_PORT = 48240
    const val TCP_PORT = 48241
    private val MAGIC = "PK1A".encodeToByteArray()
    private const val T_MEMBER: Byte = 1
    private const val T_PAIR: Byte = 2
    private const val MEMBER_PLAIN = 16 + 8 + 2 + 8

    fun discoveryKey(syncKey: ByteArray) = Crypto.hkdf(syncKey, ByteArray(0), "pocketkey discovery v1", 32)

    fun stateTag(discKey: ByteArray, state: ByteArray) = Crypto.hmac(discKey, "state".encodeToByteArray(), state).copyOf(8)

    fun encodeMember(deviceId: String, port: Int, discKey: ByteArray, state: ByteArray, ts: Long): ByteArray {
        val plain = ByteArray(MEMBER_PLAIN)
        deviceId.hexToByteArray().copyInto(plain, 0, 0, 16)
        putBe64(plain, 16, ts)
        plain[24] = (port shr 8).toByte(); plain[25] = port.toByte()
        stateTag(discKey, state).copyInto(plain, 26)
        val head = MAGIC + byteArrayOf(T_MEMBER)
        return head + Crypto.seal(discKey, plain, head)
    }

    fun encodePairing(offerId: String, port: Int, name: String): ByteArray {
        val nameB = name.encodeToByteArray().let { if (it.size > 60) it.copyOf(60) else it }
        val out = ByteArray(5 + 16 + 2 + 1 + nameB.size)
        MAGIC.copyInto(out); out[4] = T_PAIR
        offerId.hexToByteArray().copyInto(out, 5, 0, 16)
        out[21] = (port shr 8).toByte(); out[22] = port.toByte(); out[23] = nameB.size.toByte()
        nameB.copyInto(out, 24)
        return out
    }

    /** null, wenn kaputt, gefälscht oder (Mitglied) nicht unser Tresor. */
    fun decode(b: ByteArray, len: Int, discKey: ByteArray?): Announce? = runCatching {
        if (len < 5 || len > 512) return null
        if (!b.copyOf(4).contentEquals(MAGIC)) return null
        when (b[4]) {
            T_MEMBER -> {
                if (discKey == null || len != 5 + Crypto.XNONCE + MEMBER_PLAIN + Crypto.TAG) return null
                val head = b.copyOf(5)
                val plain = Crypto.open(discKey, b.copyOfRange(5, len), head) ?: return null
                val id = plain.copyOf(16).toHexString()
                var ts = 0L; for (i in 16 until 24) ts = (ts shl 8) or (plain[i].toLong() and 0xff)
                val port = ((plain[24].toInt() and 0xff) shl 8) or (plain[25].toInt() and 0xff)
                Announce(id, port, true, ts, plain.copyOfRange(26, 34), "")
            }
            T_PAIR -> {
                if (len < 24) return null
                val id = b.copyOfRange(5, 21).toHexString()
                val port = ((b[21].toInt() and 0xff) shl 8) or (b[22].toInt() and 0xff)
                val nl = b[23].toInt() and 0xff
                if (nl > 60 || len != 24 + nl) return null
                Announce(id, port, false, 0, ByteArray(8), b.copyOfRange(24, 24 + nl).decodeToString().filter { !it.isISOControl() })
            }
            else -> null
        }
    }.getOrNull()
}
