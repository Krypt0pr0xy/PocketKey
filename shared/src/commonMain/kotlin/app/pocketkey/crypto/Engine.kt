package app.pocketkey.crypto

/**
 * Kryptografische Grundbausteine. Android und PC nutzen die geprüften Implementierungen aus
 * BouncyCastle/JCE ([jvmShared]), iOS die reinen Kotlin-Implementierungen aus [PureEngine]
 * (gegen BouncyCastle und offizielle Testvektoren geprüft, siehe desktopTest).
 */
interface CryptoEngine {
    val name: String
    fun random(n: Int): ByteArray
    fun sha256(data: ByteArray): ByteArray
    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray
    fun hmacSha1(key: ByteArray, data: ByteArray): ByteArray
    fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray

    /** ChaCha20-Poly1305 (RFC 8439): Ergebnis = Chiffrat ‖ 16-Byte-Tag. */
    fun chachaSeal(key: ByteArray, nonce12: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray

    /** null, wenn Tag falsch (manipuliert oder falscher Schlüssel). */
    fun chachaOpen(key: ByteArray, nonce12: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray?

    /** Argon2id v1.3 (RFC 9106). [memKiB] in KiB. */
    fun argon2id(password: ByteArray, salt: ByteArray, memKiB: Int, iterations: Int, parallelism: Int, outLen: Int): ByteArray

    /** X25519: (privat, öffentlich). */
    fun x25519KeyPair(): Pair<ByteArray, ByteArray>
    fun x25519(priv: ByteArray, pub: ByteArray): ByteArray

    /** ML-KEM-768 (FIPS 203): (Entkapselungsschlüssel, Kapselungsschlüssel). */
    fun mlkemKeyPair(): Pair<ByteArray, ByteArray>
    /** (Chiffrat, gemeinsames Geheimnis). */
    fun mlkemEncaps(ek: ByteArray): Pair<ByteArray, ByteArray>
    fun mlkemDecaps(dk: ByteArray, ct: ByteArray): ByteArray
}

/** Plattform-Implementierung. */
expect val engine: CryptoEngine
