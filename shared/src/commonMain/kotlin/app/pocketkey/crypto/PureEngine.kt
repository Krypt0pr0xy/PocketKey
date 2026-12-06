package app.pocketkey.crypto

/** Reine Kotlin-Implementierung aller Bausteine (iOS). [rng] = Zufallsquelle des Betriebssystems. */
class PureEngine(private val rng: (Int) -> ByteArray) : CryptoEngine {
    override val name = "PocketKey (Kotlin)"
    override fun random(n: Int) = rng(n)
    override fun sha256(data: ByteArray) = Sha256.hash(data)
    override fun hmacSha256(key: ByteArray, data: ByteArray) = hmac(Sha256::hash, 64, key, data)
    override fun hmacSha1(key: ByteArray, data: ByteArray) = hmac(Sha1::hash, 64, key, data)
    override fun hmacSha512(key: ByteArray, data: ByteArray) = hmac(Sha512::hash, 128, key, data)
    override fun chachaSeal(key: ByteArray, nonce12: ByteArray, plain: ByteArray, aad: ByteArray) = ChaCha.seal(key, nonce12, plain, aad)
    override fun chachaOpen(key: ByteArray, nonce12: ByteArray, sealed: ByteArray, aad: ByteArray) = ChaCha.open(key, nonce12, sealed, aad)
    override fun argon2id(password: ByteArray, salt: ByteArray, memKiB: Int, iterations: Int, parallelism: Int, outLen: Int) =
        Argon2.argon2id(password, salt, memKiB, iterations, parallelism, outLen)
    override fun x25519KeyPair(): Pair<ByteArray, ByteArray> { val k = rng(32); return k to X25519.publicKey(k) }
    override fun x25519(priv: ByteArray, pub: ByteArray) = X25519.scalarMult(priv, pub)
    override fun mlkemKeyPair() = MlKem.keyGen(rng(32), rng(32))
    override fun mlkemEncaps(ek: ByteArray) = MlKem.encaps(ek, rng(32))
    override fun mlkemDecaps(dk: ByteArray, ct: ByteArray) = MlKem.decaps(dk, ct)
}
