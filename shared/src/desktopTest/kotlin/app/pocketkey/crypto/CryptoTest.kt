package app.pocketkey.crypto

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.digests.SHA3Digest
import org.bouncycastle.crypto.digests.SHAKEDigest
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Prüft die reinen Kotlin-Implementierungen (iOS) gegen offizielle Testvektoren und gegen
 * BouncyCastle/JCE (Android/PC) mit Zufallseingaben. Beide Seiten müssen bitgleich sein.
 */
class CryptoTest {
    private val r = SecureRandom()
    private val pure = PureEngine { n -> ByteArray(n).also { r.nextBytes(it) } }
    private fun rb(n: Int) = ByteArray(n).also { r.nextBytes(it) }
    private fun hex(s: String) = s.replace(" ", "").hexToByteArray()

    @Test fun hashesMatchJce() {
        for (len in (0..300) + listOf(1000, 4096, 10_000)) {
            val m = rb(len)
            assertContentEquals(MessageDigest.getInstance("SHA-256").digest(m), Sha256.hash(m), "sha256 $len")
            assertContentEquals(MessageDigest.getInstance("SHA-1").digest(m), Sha1.hash(m), "sha1 $len")
            assertContentEquals(MessageDigest.getInstance("SHA-512").digest(m), Sha512.hash(m), "sha512 $len")
            val k = rb(len % 200)
            assertContentEquals(BcEngine.hmacSha256(k, m), pure.hmacSha256(k, m))
            assertContentEquals(BcEngine.hmacSha1(k, m), pure.hmacSha1(k, m))
            assertContentEquals(BcEngine.hmacSha512(k, m), pure.hmacSha512(k, m))
        }
    }

    @Test fun keccakMatchesBc() {
        for (len in (0..400 step 7) + listOf(135, 136, 137, 167, 168, 169)) {
            val m = rb(len)
            fun bc(d: org.bouncycastle.crypto.Digest, n: Int) = ByteArray(n).also { d.update(m, 0, m.size); d.doFinal(it, 0) }
            assertContentEquals(bc(SHA3Digest(256), 32), Keccak.sha3_256(m))
            assertContentEquals(bc(SHA3Digest(512), 64), Keccak.sha3_512(m))
            val s1 = SHAKEDigest(128).also { it.update(m, 0, m.size) }; val o1 = ByteArray(500); s1.doFinal(o1, 0, 500)
            assertContentEquals(o1, Keccak.shake128().absorb(m).squeeze(500))
            val s2 = SHAKEDigest(256).also { it.update(m, 0, m.size) }; val o2 = ByteArray(333); s2.doFinal(o2, 0, 333)
            assertContentEquals(o2, Keccak.shake256(m, 333))
        }
    }

    @Test fun blake2bMatchesBc() {
        for (len in listOf(0, 1, 127, 128, 129, 255, 256, 257, 1024, 3000)) for (out in listOf(1, 32, 48, 64)) {
            val m = rb(len)
            val d = Blake2bDigest(out * 8); d.update(m, 0, m.size); val e = ByteArray(out); d.doFinal(e, 0)
            assertContentEquals(e, Blake2b.hash(out, m))
        }
    }

    @Test fun chachaRfc8439() {
        val key = hex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val nonce = hex("070000004041424344454647")
        val aad = hex("50515253c0c1c2c3c4c5c6c7")
        val pt = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.".encodeToByteArray()
        val sealed = pure.chachaSeal(key, nonce, pt, aad)
        assertEquals("1ae10b594f09e26a7e902ecbd0600691", sealed.copyOfRange(pt.size, sealed.size).toHexString())
        assertContentEquals(BcEngine.chachaSeal(key, nonce, pt, aad), sealed)
    }

    @Test fun chachaMatchesBcAndDetectsTampering() {
        for (len in (0..200) + listOf(1000, 65_537)) {
            val k = rb(32); val n = rb(12); val p = rb(len); val a = rb(len % 40)
            val s = pure.chachaSeal(k, n, p, a)
            assertContentEquals(BcEngine.chachaSeal(k, n, p, a), s)
            assertContentEquals(p, pure.chachaOpen(k, n, s, a))
            assertContentEquals(p, BcEngine.chachaOpen(k, n, s, a))
            val t = s.copyOf(); t[r.nextInt(t.size)] = (t[r.nextInt(t.size)].toInt() xor (1 + r.nextInt(255))).toByte()
            if (!t.contentEquals(s)) { assertNull(pure.chachaOpen(k, n, t, a)); assertNull(BcEngine.chachaOpen(k, n, t, a)) }
        }
    }

    @Test fun hchachaVector() {
        val k = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
        val n = hex("000000090000004a0000000031415927")
        assertEquals("82413b4227b27bfed30e42508a877d73a0f9e4d58a74a853c12ec41326d3ecdc", ChaCha.hchacha(k, n).toHexString())
    }

    @Test fun xchachaRoundTrip() {
        val k = rb(32)
        val s = Crypto.seal(k, "geheim".encodeToByteArray(), "aad".encodeToByteArray())
        assertEquals("geheim", Crypto.open(k, s, "aad".encodeToByteArray())!!.decodeToString())
        assertNull(Crypto.open(k, s, "andere".encodeToByteArray()))
        assertNull(Crypto.open(rb(32), s, "aad".encodeToByteArray()))
    }

    @Test fun argon2Rfc9106() {
        val tag = Argon2.argon2id(ByteArray(32) { 1 }, ByteArray(16) { 2 }, 32, 3, 4, 32, ByteArray(8) { 3 }, ByteArray(12) { 4 })
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", tag.toHexString())
    }

    @Test fun argon2MatchesBc() {
        for ((m, t, p) in listOf(Triple(64, 1, 1), Triple(256, 2, 2), Triple(1024, 3, 4), Triple(100, 1, 3), Triple(4096, 2, 1), Triple(2048, 1, 8))) {
            val pw = rb(r.nextInt(64)); val salt = rb(16 + r.nextInt(16))
            assertContentEquals(BcEngine.argon2id(pw, salt, m, t, p, 32), pure.argon2id(pw, salt, m, t, p, 32), "m=$m t=$t p=$p")
        }
        val pw = rb(20); val salt = rb(16)
        assertContentEquals(BcEngine.argon2id(pw, salt, 512, 2, 2, 100), pure.argon2id(pw, salt, 512, 2, 2, 100))
    }

    @Test fun x25519Rfc7748() {
        val k = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val u = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552", X25519.scalarMult(k, u).toHexString())
        val a = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", X25519.publicKey(a).toHexString())
    }

    @Test fun x25519MatchesBc() {
        repeat(50) {
            val (pa, qa) = BcEngine.x25519KeyPair(); val (pb, qb) = pure.x25519KeyPair()
            assertContentEquals(qa, X25519.publicKey(pa))
            assertContentEquals(BcEngine.x25519(pa, qb), pure.x25519(pb, qa))
            val anyU = rb(32)
            assertContentEquals(BcEngine.x25519(pa, anyU), pure.x25519(pa, anyU))
        }
    }

    @Test fun divQExact() {
        for (a in 0 until (1 shl 23)) if (MlKem.divQ(a) != a / 3329) error("divQ $a")
    }

    @Test fun mlkemInteropWithBc() {
        repeat(20) {
            val (dkP, ekP) = pure.mlkemKeyPair()
            val (ct1, ss1) = BcEngine.mlkemEncaps(ekP)
            assertContentEquals(ss1, pure.mlkemDecaps(dkP, ct1))
            assertContentEquals(ss1, BcEngine.mlkemDecaps(dkP, ct1))
            val (dkB, ekB) = BcEngine.mlkemKeyPair()
            val (ct2, ss2) = pure.mlkemEncaps(ekB)
            assertContentEquals(ss2, BcEngine.mlkemDecaps(dkB, ct2))
            assertContentEquals(ss2, pure.mlkemDecaps(dkB, ct2))
            // Implizite Ablehnung: manipuliertes Chiffrat -> beide liefern denselben Pseudozufalls-Schlüssel
            val bad = ct2.copyOf(); bad[r.nextInt(bad.size)] = (bad[0].toInt() xor 0x55).toByte()
            if (!bad.contentEquals(ct2)) {
                val x = pure.mlkemDecaps(dkB, bad)
                assertContentEquals(BcEngine.mlkemDecaps(dkB, bad), x)
                assertTrue(!x.contentEquals(ss2))
            }
        }
        // Schlüssel mit Koeffizient >= q wird abgelehnt
        val (_, ek) = pure.mlkemKeyPair()
        val bad = ek.copyOf(); bad[0] = 0xff.toByte(); bad[1] = (bad[1].toInt() or 0x0f).toByte()
        assertTrue(!MlKem.checkEk(bad))
    }

    @Test fun hkdfRfc5869() {
        // RFC 5869, Testfall 1 (info als Bytes 0xf0..0xf9 ist kein Text: eigener Vergleich über HMAC)
        val ikm = ByteArray(22) { 0x0b }
        val salt = hex("000102030405060708090a0b0c")
        val prk = BcEngine.hmacSha256(salt, ikm)
        assertEquals("077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5", prk.toHexString())
        val okm = Crypto.hkdf(ikm, salt, "pocketkey", 64)
        val gen = org.bouncycastle.crypto.generators.HKDFBytesGenerator(org.bouncycastle.crypto.digests.SHA256Digest())
        gen.init(org.bouncycastle.crypto.params.HKDFParameters(ikm, salt, "pocketkey".encodeToByteArray()))
        assertContentEquals(ByteArray(64).also { gen.generateBytes(it, 0, 64) }, okm)
    }

    @Test fun base32AndCodes() {
        assertEquals("MZXW6YTBOI", Crypto.toBase32("foobar".encodeToByteArray()))
        assertContentEquals("foobar".encodeToByteArray(), Crypto.fromBase32("mzxw 6ytb-oi======"))
        val k = rb(32)
        val c = Crypto.groupedCode(k)
        assertContentEquals(k, Crypto.parseGroupedCode(c))
        assertNull(Crypto.parseGroupedCode(c.replaceRange(0, 1, if (c[0] == 'A') "B" else "A")))
        assertNotNull(Crypto.parseGroupedCode(c.lowercase()))
        val counts = IntArray(10); repeat(10_000) { counts[Crypto.uniform(10)]++ }
        assertTrue(counts.all { it in 800..1200 })
    }
}
