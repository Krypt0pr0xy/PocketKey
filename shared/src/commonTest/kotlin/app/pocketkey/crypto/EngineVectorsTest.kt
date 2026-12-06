package app.pocketkey.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Testvektoren gegen die Plattform-Engine (JVM: BouncyCastle, iOS: reines Kotlin mit SecRandom). */
class EngineVectorsTest {
    private fun hex(s: String) = s.replace(" ", "").hexToByteArray()

    @Test fun sha256AndHmac() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", engine.sha256("abc".encodeToByteArray()).toHexString())
        // RFC 4231 Testfall 2
        assertEquals("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            engine.hmacSha256("Jefe".encodeToByteArray(), "what do ya want for nothing?".encodeToByteArray()).toHexString())
    }

    @Test fun chachaRfc8439() {
        val key = hex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val nonce = hex("070000004041424344454647")
        val aad = hex("50515253c0c1c2c3c4c5c6c7")
        val pt = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.".encodeToByteArray()
        val sealed = engine.chachaSeal(key, nonce, pt, aad)
        assertEquals("1ae10b594f09e26a7e902ecbd0600691", sealed.copyOfRange(pt.size, sealed.size).toHexString())
        assertContentEquals(pt, engine.chachaOpen(key, nonce, sealed, aad))
        sealed[3] = (sealed[3].toInt() xor 1).toByte()
        assertNull(engine.chachaOpen(key, nonce, sealed, aad))
    }

    @Test fun xchachaRoundTrip() {
        val k = engine.random(32)
        val s = Crypto.seal(k, "geheim".encodeToByteArray(), "aad".encodeToByteArray())
        assertEquals("geheim", Crypto.open(k, s, "aad".encodeToByteArray())!!.decodeToString())
        assertNull(Crypto.open(k, s, "andere".encodeToByteArray()))
    }

    @Test fun argon2Rfc9106() {
        val tag = Argon2.argon2id(ByteArray(32) { 1 }, ByteArray(16) { 2 }, 32, 3, 4, 32, ByteArray(8) { 3 }, ByteArray(12) { 4 })
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", tag.toHexString())
    }

    @Test fun x25519Rfc7748() {
        val k = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val u = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552", engine.x25519(k, u).toHexString())
        val (pa, qa) = engine.x25519KeyPair(); val (pb, qb) = engine.x25519KeyPair()
        assertContentEquals(engine.x25519(pa, qb), engine.x25519(pb, qa))
    }

    @Test fun mlkemRoundTrip() {
        val (dk, ek) = engine.mlkemKeyPair()
        val (ct, ss) = engine.mlkemEncaps(ek)
        assertContentEquals(ss, engine.mlkemDecaps(dk, ct))
        val bad = ct.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertEquals(false, ss.contentEquals(engine.mlkemDecaps(dk, bad)))
    }

    @Test fun randomIsNotConstant() {
        assertEquals(false, engine.random(32).contentEquals(engine.random(32)))
    }
}
