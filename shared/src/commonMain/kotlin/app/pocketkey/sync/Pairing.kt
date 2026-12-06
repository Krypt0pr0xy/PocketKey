package app.pocketkey.sync

import app.pocketkey.crypto.Crypto
import app.pocketkey.crypto.engine
import app.pocketkey.crypto.wipe
import app.pocketkey.data.JsonCfg
import app.pocketkey.data.KeySlots
import app.pocketkey.net.Framed
import app.pocketkey.net.Net
import app.pocketkey.net.NetException
import app.pocketkey.platform.Lock
import app.pocketkey.platform.nowMillis
import app.pocketkey.platform.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.concurrent.Volatile

/**
 * Kopplung eines neuen Geräts (hybrid post-quanten-sicher).
 *
 * - Kopplungscode: 120 Bit Zufall (24 Zeichen, im QR-Code enthalten). Er geht nie über das Netz; er fließt
 *   zusammen mit X25519 und ML-KEM-768 in den Schlüssel. Wer mithört, sieht nur Zufall; ein aktiver Angreifer
 *   (Mann in der Mitte) müsste den Code erraten: 2^120 Möglichkeiten, höchstens [MAX_ATTEMPTS] Versuche.
 * - Übertragen werden nur die Schlüsselfächer: der Tresorschlüssel ist darin mit dem Master-Passwort
 *   (Argon2id) verpackt. Das neue Gerät braucht also zusätzlich das Master-Passwort.
 * - Einladung gilt 5 Minuten, eine Kopplung gleichzeitig, nach Erfolg verbraucht.
 */
object Pairing {
    val MAGIC = "PKEY-PAIR-1".encodeToByteArray()
    const val MAX_ATTEMPTS = 5
    const val CODE_BYTES = 15   // 120 Bit -> 24 Base32-Zeichen

    @Serializable private data class Grant(val slots: String, val vaultName: String, val deviceId: String, val deviceName: String)
    @Serializable private data class Joined(val deviceId: String, val deviceName: String, val platform: String)

    fun newCode(): String = Crypto.toBase32(Crypto.random(CODE_BYTES)).chunked(4).joinToString("-")

    /** Code normalisieren (Leerzeichen, Kleinbuchstaben, Verwechslungen 0/O, 1/I, 8/B). */
    fun normalize(code: String): String? {
        val c = code.uppercase().replace('0', 'O').replace('1', 'I').replace('8', 'B').filter { it.isLetterOrDigit() }
        if (c.length != 24 || Crypto.fromBase32(c) == null) return null
        return c
    }

    class Offer(val code: String, val expires: Long, val offerId: String = Crypto.random(16).toHexString()) {
        private val lock = Lock()
        var attempts = 0; private set
        var busy = false; private set
        @Volatile var used = false
        fun active() = !used && nowMillis() < expires && attempts < MAX_ATTEMPTS
        /** Atomar: nur eine Kopplung gleichzeitig, jeder Versuch zählt sofort. */
        fun begin(): Boolean = lock.withLock { if (!active() || busy) false else { busy = true; attempts++; true } }
        fun end() = lock.withLock { busy = false }
    }

    private fun secret(code: String) = Crypto.sha256("pocketkey pair code v1|".encodeToByteArray(), normalize(code)!!.encodeToByteArray())

    /** Bestehendes, entsperrtes Gerät: beantwortet eine Kopplungsanfrage (MAGIC bereits gelesen). */
    fun serve(f: Framed, offer: Offer?, slots: KeySlots?, vaultName: String, deviceId: String, deviceName: String, onJoined: (id: String, name: String, platform: String) -> Unit) {
        f.conn.setTimeout(30_000)
        if (offer == null || slots == null || !offer.begin()) { f.sendRaw("closed".encodeToByteArray()); return }
        try {
            f.sendRaw("open".encodeToByteArray())
            val h = Handshake.run(f, MAGIC, initiator = false, first = null)
            val s = secret(offer.code)
            val (tx, rx) = try { Handshake.confirm(f, s, h, initiator = false, "pocketkey pairing v1") } finally { s.wipe() }
            val grant = JsonCfg.encodeToString(Grant(JsonCfg.encodeToString(slots), vaultName, deviceId, deviceName)).encodeToByteArray()
            f.sendRaw(engine.chachaSeal(tx, ByteArray(12), grant, MAGIC))
            val j = engine.chachaOpen(rx, ByteArray(12), f.recvRaw(4096), MAGIC) ?: throw AuthException()
            val joined = JsonCfg.decodeFromString<Joined>(j.decodeToString())
            offer.used = true
            tx.wipe(); rx.wipe()
            onJoined(joined.deviceId.take(64), joined.deviceName.take(60), joined.platform.take(20))
        } finally { offer.end() }
    }

    class Result(val slots: KeySlots, val vaultName: String, val peerId: String, val peerName: String)

    /** Neues Gerät: holt mit dem Code die Schlüsselfächer vom Gerät unter [host]:[port]. */
    fun join(host: String, port: Int, code: String, deviceId: String, deviceName: String, platform: String): Result {
        val s = secret(code)
        val f = Framed(Net.connect(host, port, 8_000))
        try {
            f.conn.setTimeout(30_000)
            f.sendRaw(MAGIC)
            if (f.recvRaw(16).decodeToString() != "open") throw NetException("Kopplung auf dem anderen Gerät nicht (mehr) aktiv")
            val h = Handshake.run(f, MAGIC, initiator = true, first = null)
            val (tx, rx) = try { Handshake.confirm(f, s, h, initiator = true, "pocketkey pairing v1") } catch (e: AuthException) { throw NetException("Falscher Kopplungscode") }
            val g = engine.chachaOpen(rx, ByteArray(12), f.recvRaw(64 * 1024), MAGIC) ?: throw AuthException()
            val grant = JsonCfg.decodeFromString<Grant>(g.decodeToString())
            val slots = JsonCfg.decodeFromString<KeySlots>(grant.slots)
            if (!slots.kdf.acceptable()) throw ProtocolException("Unsichere Schlüsselparameter")
            f.sendRaw(engine.chachaSeal(tx, ByteArray(12), JsonCfg.encodeToString(Joined(deviceId, deviceName, platform)).encodeToByteArray(), MAGIC))
            tx.wipe(); rx.wipe()
            return Result(slots, grant.vaultName.take(60), grant.deviceId.take(64), grant.deviceName.take(60))
        } finally { s.wipe(); f.close() }
    }
}

/** Inhalt des Kopplungs-QR-Codes: pocketkey://pair?c=CODE&p=PORT&h=IP1,IP2&n=NAME */
object PairQr {
    data class Info(val code: String, val port: Int, val hosts: List<String>, val name: String)

    fun encode(code: String, port: Int, hosts: List<String>, name: String): String =
        "pocketkey://pair?c=${code.replace("-", "")}&p=$port&h=${hosts.take(6).joinToString(",")}&n=${Crypto.b64url(name.take(40).encodeToByteArray())}"

    fun decode(s: String): Info? = runCatching {
        if (!s.startsWith("pocketkey://pair?")) return null
        val q = s.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val code = Pairing.normalize(q["c"] ?: return null) ?: return null
        val port = q["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val hosts = (q["h"] ?: "").split(',').filter { it.isNotBlank() && it.length <= 45 && it.all { c -> c.isDigit() || c == '.' || c == ':' || c in 'a'..'f' } }
        val name = runCatching { Crypto.unb64url(q["n"] ?: "").decodeToString() }.getOrDefault("").filter { !it.isISOControl() }
        Info(code, port, hosts, name)
    }.getOrNull()
}
