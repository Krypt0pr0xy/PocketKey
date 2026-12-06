package app.pocketkey.sync

import app.pocketkey.crypto.Crypto
import app.pocketkey.crypto.concat
import app.pocketkey.crypto.ctEquals
import app.pocketkey.crypto.engine
import app.pocketkey.crypto.putBe64
import app.pocketkey.crypto.wipe
import app.pocketkey.net.Conn
import app.pocketkey.net.Framed
import app.pocketkey.net.NetException

class AuthException : Exception("Gerät gehört nicht zu deinem Tresor")
class ProtocolException(msg: String) : Exception(msg)

/** Ergebnis eines hybriden Schlüsselaustauschs (X25519 + ML-KEM-768). */
internal class Hybrid(val transcript: ByteArray, val ikm: ByteArray)

internal object Handshake {
    const val NONCE = 16
    val X = 32
    val EK = app.pocketkey.crypto.MlKem.EK_LEN
    val CT = app.pocketkey.crypto.MlKem.CT_LEN
    /** Größte erlaubte erste Nachricht vor jeder Authentisierung. */
    const val FIRST_MAX = 4096

    private fun hasMagic(b: ByteArray, magic: ByteArray, len: Int) = b.size == len && b.copyOf(magic.size).contentEquals(magic)

    /**
     * Initiator schickt frischen X25519-Schlüssel, Zufall, ML-KEM-Schlüssel; Antwortender X25519, Zufall, ML-KEM-Chiffrat.
     * Ergebnis: Transkript-Hash und gemeinsames Material (X25519 ‖ ML-KEM). Ein Angreifer müsste beide brechen.
     */
    fun run(f: Framed, magic: ByteArray, initiator: Boolean, first: ByteArray?): Hybrid {
        val (xPriv, xPub) = engine.x25519KeyPair()
        val myNonce = Crypto.random(NONCE)
        val initLen = magic.size + X + NONCE + EK
        val respLen = magic.size + X + NONCE + CT
        val initMsg: ByteArray; val respMsg: ByteArray; val xShared: ByteArray; val kemShared: ByteArray
        if (initiator) {
            val (dk, ek) = engine.mlkemKeyPair()
            initMsg = concat(magic, xPub, myNonce, ek)
            f.sendRaw(initMsg)
            respMsg = f.recvRaw(FIRST_MAX)
            if (!hasMagic(respMsg, magic, respLen)) throw ProtocolException("kein PocketKey-Gerät oder andere Version")
            var o = magic.size
            xShared = engine.x25519(xPriv, respMsg.copyOfRange(o, o + X)); o += X + NONCE
            kemShared = engine.mlkemDecaps(dk, respMsg.copyOfRange(o, o + CT))
            dk.wipe()
        } else {
            initMsg = first ?: f.recvRaw(FIRST_MAX)
            if (!hasMagic(initMsg, magic, initLen)) throw ProtocolException("kein PocketKey-Gerät oder andere Version")
            var o = magic.size
            xShared = engine.x25519(xPriv, initMsg.copyOfRange(o, o + X)); o += X + NONCE
            val (ct, ss) = try { engine.mlkemEncaps(initMsg.copyOfRange(o, o + EK)) } catch (e: IllegalArgumentException) { throw ProtocolException("ungültiger Schlüssel") }
            kemShared = ss
            respMsg = concat(magic, xPub, myNonce, ct)
            f.sendRaw(respMsg)
        }
        xPriv.wipe()
        // Manipulierte X25519-Schlüssel kleiner Ordnung ergeben Null: ablehnen
        if (xShared.all { it == 0.toByte() }) throw ProtocolException("ungültiger Schlüssel")
        val ikm = concat(xShared, kemShared)
        xShared.wipe(); kemShared.wipe()
        return Hybrid(Crypto.sha256(initMsg, respMsg), ikm)
    }

    /**
     * Gegenseitiger Nachweis: der Initiator beweist zuerst, der Antwortende verrät nichts, solange der Beweis nicht stimmt.
     * Liefert (Sende-, Empfangsschlüssel).
     */
    fun confirm(f: Framed, secret: ByteArray, h: Hybrid, initiator: Boolean, label: String): Pair<ByteArray, ByteArray> {
        val okm = Crypto.hkdf(concat(secret, h.ikm), h.transcript, label, 128)
        h.ikm.wipe()
        val kI = okm.copyOfRange(0, 32); val kR = okm.copyOfRange(32, 64)
        val cI = okm.copyOfRange(64, 96); val cR = okm.copyOfRange(96, 128)
        okm.wipe()
        val myProof = Crypto.hmac(if (initiator) cI else cR, h.transcript)
        val expected = Crypto.hmac(if (initiator) cR else cI, h.transcript)
        if (initiator) {
            f.sendRaw(myProof)
            val p = try { f.recvRaw(64) } catch (e: Exception) { throw AuthException() }
            if (!ctEquals(p, expected)) throw AuthException()
        } else {
            val p = f.recvRaw(64)
            if (!ctEquals(p, expected)) throw AuthException()
            f.sendRaw(myProof)
        }
        cI.wipe(); cR.wipe()
        return if (initiator) kI to kR else kR to kI
    }
}

/**
 * Verschlüsselter Kanal zwischen zwei Geräten desselben Tresors.
 * Sitzungsschlüssel = HKDF(Sync-Schlüssel ‖ X25519 ‖ ML-KEM-768, Salt = Transkript): hybrid post-quanten-sicher,
 * Forward Secrecy, gegenseitige Authentisierung über den Sync-Schlüssel (aus dem Tresorschlüssel abgeleitet).
 * Daten: ChaCha20-Poly1305, je Richtung eigener Schlüssel, Zähler-Nonces (Replay/Reihenfolge geschützt).
 */
class SecureChannel private constructor(private val f: Framed, private val tx: ByteArray, private val rx: ByteArray) {
    val conn: Conn get() = f.conn
    private var txCtr = 0L
    private var rxCtr = 0L

    private fun nonce(c: Long) = ByteArray(12).also { putBe64(it, 4, c) }

    fun send(plain: ByteArray) { f.sendRaw(engine.chachaSeal(tx, nonce(txCtr++), plain, AAD)) }
    fun recv(): ByteArray = engine.chachaOpen(rx, nonce(rxCtr++), f.recvRaw(), AAD) ?: throw NetException("Nachricht manipuliert")
    fun sendText(s: String) = send(s.encodeToByteArray())
    fun recvText() = recv().decodeToString()

    fun close() { tx.wipe(); rx.wipe(); f.close() }

    companion object {
        val MAGIC = "PKEY-SYNC-1".encodeToByteArray()
        private val AAD = "pocketkey channel v1".encodeToByteArray()

        fun handshake(f: Framed, syncKey: ByteArray, initiator: Boolean, first: ByteArray? = null): SecureChannel {
            require(syncKey.size == 32)
            f.conn.setTimeout(15_000)
            val h = Handshake.run(f, MAGIC, initiator, first)
            val (tx, rx) = Handshake.confirm(f, syncKey, h, initiator, "pocketkey session v1")
            f.conn.setTimeout(60_000)
            return SecureChannel(f, tx, rx)
        }
    }
}
