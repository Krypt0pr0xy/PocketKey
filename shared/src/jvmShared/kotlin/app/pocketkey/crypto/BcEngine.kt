package app.pocketkey.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMExtractor
import org.bouncycastle.pqc.crypto.mlkem.MLKEMGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyGenerationParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyPairGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPrivateKeyParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom

/** Android/PC: geprüfte Implementierungen aus BouncyCastle und der Java-Kryptografie (JCE). */
object BcEngine : CryptoEngine {
    override val name = "BouncyCastle"
    private val rnd = SecureRandom()

    override fun random(n: Int) = ByteArray(n).also { synchronized(rnd) { rnd.nextBytes(it) } }
    override fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
    private fun mac(d: org.bouncycastle.crypto.Digest, key: ByteArray, data: ByteArray): ByteArray {
        val m = org.bouncycastle.crypto.macs.HMac(d)
        m.init(KeyParameter(key)); m.update(data, 0, data.size)
        return ByteArray(m.macSize).also { m.doFinal(it, 0) }
    }
    override fun hmacSha256(key: ByteArray, data: ByteArray) = mac(org.bouncycastle.crypto.digests.SHA256Digest(), key, data)
    override fun hmacSha1(key: ByteArray, data: ByteArray) = mac(org.bouncycastle.crypto.digests.SHA1Digest(), key, data)
    override fun hmacSha512(key: ByteArray, data: ByteArray) = mac(org.bouncycastle.crypto.digests.SHA512Digest(), key, data)

    private fun aead(enc: Boolean, key: ByteArray, nonce: ByteArray, input: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == 32 && nonce.size == 12)
        val c = ChaCha20Poly1305()
        c.init(enc, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(c.getOutputSize(input.size))
        val n = c.processBytes(input, 0, input.size, out, 0)
        val m = c.doFinal(out, n)
        return if (n + m == out.size) out else out.copyOf(n + m)
    }

    override fun chachaSeal(key: ByteArray, nonce12: ByteArray, plain: ByteArray, aad: ByteArray) = aead(true, key, nonce12, plain, aad)
    override fun chachaOpen(key: ByteArray, nonce12: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? =
        if (sealed.size < 16) null else runCatching { aead(false, key, nonce12, sealed, aad) }.getOrNull()

    override fun argon2id(password: ByteArray, salt: ByteArray, memKiB: Int, iterations: Int, parallelism: Int, outLen: Int): ByteArray {
        val g = Argon2BytesGenerator()
        g.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withIterations(iterations).withMemoryAsKB(memKiB).withParallelism(parallelism).withSalt(salt).build(),
        )
        return ByteArray(outLen).also { g.generateBytes(password, it) }
    }

    override fun x25519KeyPair(): Pair<ByteArray, ByteArray> {
        val k = X25519PrivateKeyParameters(rnd)
        return k.encoded to k.generatePublicKey().encoded
    }

    override fun x25519(priv: ByteArray, pub: ByteArray): ByteArray {
        require(priv.size == 32 && pub.size == 32)
        val a = X25519Agreement(); a.init(X25519PrivateKeyParameters(priv, 0))
        return ByteArray(32).also { a.calculateAgreement(X25519PublicKeyParameters(pub, 0), it, 0) }
    }

    override fun mlkemKeyPair(): Pair<ByteArray, ByteArray> {
        val g = MLKEMKeyPairGenerator(); g.init(MLKEMKeyGenerationParameters(rnd, MLKEMParameters.ml_kem_768))
        val kp = g.generateKeyPair()
        return (kp.private as MLKEMPrivateKeyParameters).encoded to (kp.public as MLKEMPublicKeyParameters).encoded
    }

    override fun mlkemEncaps(ek: ByteArray): Pair<ByteArray, ByteArray> {
        require(ek.size == MlKem.EK_LEN && MlKem.checkEk(ek)) { "ungültiger ML-KEM-Schlüssel" }
        val e = MLKEMGenerator(rnd).generateEncapsulated(MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, ek))
        return e.encapsulation to e.secret
    }

    override fun mlkemDecaps(dk: ByteArray, ct: ByteArray): ByteArray {
        require(dk.size == MlKem.DK_LEN && ct.size == MlKem.CT_LEN) { "ungültige ML-KEM-Länge" }
        return MLKEMExtractor(MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_768, dk)).extractSecret(ct)
    }
}

actual val engine: CryptoEngine get() = BcEngine
