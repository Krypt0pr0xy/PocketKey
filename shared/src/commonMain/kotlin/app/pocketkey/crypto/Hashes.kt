package app.pocketkey.crypto

/** Reine Kotlin-Hashfunktionen (für iOS; auf der JVM gegen JCE/BouncyCastle getestet). */
internal object Sha256 {
    private val K = intArrayOf(
        0x428a2f98, 0x71374491, -0x4a3f0431, -0x164a245b, 0x3956c25b, 0x59f111f1, -0x6dc07d5c, -0x54e3a12b,
        -0x27f85568, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, -0x7f214e02, -0x6423f959, -0x3e640e8c,
        -0x1b64963f, -0x1041b87a, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        -0x67c1aeae, -0x57ce3993, -0x4ffcd838, -0x40a68039, -0x391ff40d, -0x2a586eb9, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, -0x7e3d36d2, -0x6d8dd37b,
        -0x5d40175f, -0x57e599b5, -0x3db47490, -0x3893ae5d, -0x2e6d17e7, -0x2966f9dc, -0xbf1ca7b, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, -0x7b3787ec, -0x7338fdf8, -0x6f410006, -0x5baf9315, -0x41065c09, -0x398e870e,
    )

    fun hash(msg: ByteArray): ByteArray {
        val h = intArrayOf(0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6, 0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19)
        val padded = pad(msg, false)
        val w = IntArray(64)
        for (blk in 0 until padded.size / 64) {
            for (i in 0 until 16) w[i] = be32(padded, blk * 64 + i * 4)
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (i in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = hh + s1 + ch + K[i] + w[i]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val t2 = s0 + maj
                hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        return ByteArray(32).also { o -> for (i in 0 until 8) putBe32(o, i * 4, h[i]) }
    }

    /** Merkle-Damgård-Auffüllung für 64-Byte-Blöcke (SHA-1/SHA-256). */
    fun pad(msg: ByteArray, @Suppress("UNUSED_PARAMETER") le: Boolean): ByteArray {
        val len = msg.size
        val total = ((len + 9 + 63) / 64) * 64
        val p = ByteArray(total)
        msg.copyInto(p)
        p[len] = 0x80.toByte()
        putBe64(p, total - 8, len.toLong() * 8)
        return p
    }
}

internal object Sha1 {
    fun hash(msg: ByteArray): ByteArray {
        val h = intArrayOf(0x67452301, -0x10325477, -0x67452302, 0x10325476, -0x3c2d1e10)
        val p = Sha256.pad(msg, false)
        val w = IntArray(80)
        for (blk in 0 until p.size / 64) {
            for (i in 0 until 16) w[i] = be32(p, blk * 64 + i * 4)
            for (i in 16 until 80) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]; var e = h[4]
            for (i in 0 until 80) {
                val (f, k) = when {
                    i < 20 -> ((b and c) or (b.inv() and d)) to 0x5a827999
                    i < 40 -> (b xor c xor d) to 0x6ed9eba1
                    i < 60 -> ((b and c) or (b and d) or (c and d)) to -0x70e44324
                    else -> (b xor c xor d) to -0x359d3e2a
                }
                val t = a.rotateLeft(5) + f + e + k + w[i]
                e = d; d = c; c = b.rotateLeft(30); b = a; a = t
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e
        }
        return ByteArray(20).also { o -> for (i in 0 until 5) putBe32(o, i * 4, h[i]) }
    }
}

internal object Sha512 {
    private val K = longArrayOf(
        0x428a2f98d728ae22, 0x7137449123ef65cd, -0x4a3f043013b2c4d1, -0x164a245a7e762444, 0x3956c25bf348b538, 0x59f111f1b605d019, -0x6dc07d5b50e6b065, -0x54e3a12a25927ee8,
        -0x27f855675cfcfdbe, 0x12835b0145706fbe, 0x243185be4ee4b28c, 0x550c7dc3d5ffb4e2, 0x72be5d74f27b896f, -0x7f214e01c4e9694f, -0x6423f958da38edcb, -0x3e640e8b3096d96c,
        -0x1b64963e610eb52e, -0x1041b879c7b0da1d, 0x0fc19dc68b8cd5b5, 0x240ca1cc77ac9c65, 0x2de92c6f592b0275, 0x4a7484aa6ea6e483, 0x5cb0a9dcbd41fbd4, 0x76f988da831153b5,
        -0x67c1aead11992055, -0x57ce3992d24bcdf0, -0x4ffcd8376704dec1, -0x40a680384110f11c, -0x391ff40cc257703e, -0x2a586eb86cf558db, 0x06ca6351e003826f, 0x142929670a0e6e70,
        0x27b70a8546d22ffc, 0x2e1b21385c26c926, 0x4d2c6dfc5ac42aed, 0x53380d139d95b3df, 0x650a73548baf63de, 0x766a0abb3c77b2a8, -0x7e3d36d1b812511a, -0x6d8dd37aeb7dcac5,
        -0x5d40175eb30efc9c, -0x57e599b443bdcfff, -0x3db4748f2f07686f, -0x3893ae5cf9ab41d0, -0x2e6d17e62910ade8, -0x2966f9dbaa9a56f0, -0x0bf1ca7aa88edfd6, 0x106aa07032bbd1b8,
        0x19a4c116b8d2d0c8, 0x1e376c085141ab53, 0x2748774cdf8eeb99, 0x34b0bcb5e19b48a8, 0x391c0cb3c5c95a63, 0x4ed8aa4ae3418acb, 0x5b9cca4f7763e373, 0x682e6ff3d6b2b8a3,
        0x748f82ee5defb2fc, 0x78a5636f43172f60, -0x7b3787eb5e0f548e, -0x7338fdf7e59bc614, -0x6f410005dc9ce1d8, -0x5baf9314217d4217, -0x41065c084d3986eb, -0x398e870d1c8dacd5,
        -0x35d8c13115d99e64, -0x2e794738de3f3df9, -0x15258229321f14e2, -0x0a82b08011912e88, 0x06f067aa72176fba, 0x0a637dc5a2c898a6, 0x113f9804bef90dae, 0x1b710b35131c471b,
        0x28db77f523047d84, 0x32caab7b40c72493, 0x3c9ebe0a15c9bebc, 0x431d67c49c100d4c, 0x4cc5d4becb3e42b6, 0x597f299cfc657e2a, 0x5fcb6fab3ad6faec, 0x6c44198c4a475817,
    )

    fun hash(msg: ByteArray): ByteArray {
        val h = longArrayOf(
            0x6a09e667f3bcc908, -0x4498517a7b3558c5, 0x3c6ef372fe94f82b, -0x5ab00ac5a0e2c90f,
            0x510e527fade682d1, -0x64fa9773d4c193e1, 0x1f83d9abfb41bd6b, 0x5be0cd19137e2179,
        )
        val len = msg.size
        val total = ((len + 17 + 127) / 128) * 128
        val p = ByteArray(total)
        msg.copyInto(p); p[len] = 0x80.toByte(); putBe64(p, total - 8, len.toLong() * 8)
        val w = LongArray(80)
        for (blk in 0 until total / 128) {
            for (i in 0 until 16) { var v = 0L; for (j in 0 until 8) v = (v shl 8) or (p[blk * 128 + i * 8 + j].toLong() and 0xff); w[i] = v }
            for (i in 16 until 80) {
                val s0 = w[i - 15].rotateRight(1) xor w[i - 15].rotateRight(8) xor (w[i - 15] ushr 7)
                val s1 = w[i - 2].rotateRight(19) xor w[i - 2].rotateRight(61) xor (w[i - 2] ushr 6)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (i in 0 until 80) {
                val s1 = e.rotateRight(14) xor e.rotateRight(18) xor e.rotateRight(41)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = hh + s1 + ch + K[i] + w[i]
                val s0 = a.rotateRight(28) xor a.rotateRight(34) xor a.rotateRight(39)
                val maj = (a and b) xor (a and c) xor (b and c)
                hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + s0 + maj
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        return ByteArray(64).also { o -> for (i in 0 until 8) putBe64(o, i * 8, h[i]) }
    }
}

internal fun hmac(hash: (ByteArray) -> ByteArray, block: Int, key: ByteArray, data: ByteArray): ByteArray {
    val k = if (key.size > block) hash(key) else key
    val ipad = ByteArray(block) { i -> ((if (i < k.size) k[i].toInt() else 0) xor 0x36).toByte() }
    val opad = ByteArray(block) { i -> ((if (i < k.size) k[i].toInt() else 0) xor 0x5c).toByte() }
    return hash(opad + hash(ipad + data))
}

/** Keccak-f[1600] mit SHA3-256/512 und SHAKE128/256 (FIPS 202), für ML-KEM. */
internal class Keccak(private val rate: Int, private val dsByte: Int) {
    private val st = LongArray(25)
    private val buf = ByteArray(200)
    private var pos = 0
    private var squeezing = false

    fun absorb(data: ByteArray): Keccak {
        check(!squeezing)
        for (b in data) {
            buf[pos++] = b
            if (pos == rate) { xorBlock(); permute(st); pos = 0 }
        }
        return this
    }

    private fun xorBlock() {
        for (i in 0 until rate / 8) st[i] = st[i] xor le64(buf, i * 8)
    }

    private fun finish() {
        for (i in pos until rate) buf[i] = 0
        buf[pos] = (buf[pos].toInt() xor dsByte).toByte()
        buf[rate - 1] = (buf[rate - 1].toInt() xor 0x80).toByte()
        xorBlock(); permute(st)
        squeezing = true; pos = 0
        fillOut()
    }

    private fun fillOut() { for (i in 0 until rate / 8) putLe64(buf, i * 8, st[i]) }

    fun squeeze(n: Int): ByteArray {
        if (!squeezing) finish()
        val out = ByteArray(n)
        for (i in 0 until n) {
            if (pos == rate) { permute(st); fillOut(); pos = 0 }
            out[i] = buf[pos++]
        }
        return out
    }

    companion object {
        private val RC = longArrayOf(
            0x0000000000000001L, 0x0000000000008082L, -0x7fffffffffff7f76L, -0x7fffffff7fff8000L,
            0x000000000000808bL, 0x0000000080000001L, -0x7fffffff7fff7f7fL, -0x7fffffffffff7ff7L,
            0x000000000000008aL, 0x0000000000000088L, 0x0000000080008009L, 0x000000008000000aL,
            0x000000008000808bL, -0x7fffffffffffff75L, -0x7fffffffffff7f77L, -0x7fffffffffff7ffdL,
            -0x7fffffffffff7ffeL, -0x7fffffffffffff80L, 0x000000000000800aL, -0x7fffffff7ffffff6L,
            -0x7fffffff7fff7f7fL, -0x7fffffffffff7f80L, 0x0000000080000001L, -0x7fffffff7fff7ff8L,
        )
        private val ROT = intArrayOf(0, 1, 62, 28, 27, 36, 44, 6, 55, 20, 3, 10, 43, 25, 39, 41, 45, 15, 21, 8, 18, 2, 61, 56, 14)

        fun permute(a: LongArray) {
            val c = LongArray(5); val b = LongArray(25)
            for (round in 0 until 24) {
                for (x in 0 until 5) c[x] = a[x] xor a[x + 5] xor a[x + 10] xor a[x + 15] xor a[x + 20]
                for (x in 0 until 5) {
                    val d = c[(x + 4) % 5] xor c[(x + 1) % 5].rotateLeft(1)
                    for (y in 0 until 25 step 5) a[y + x] = a[y + x] xor d
                }
                for (x in 0 until 5) for (y in 0 until 5) {
                    b[y + 5 * ((2 * x + 3 * y) % 5)] = a[x + 5 * y].rotateLeft(ROT[x + 5 * y])
                }
                for (y in 0 until 25 step 5) for (x in 0 until 5) a[y + x] = b[y + x] xor (b[y + (x + 1) % 5].inv() and b[y + (x + 2) % 5])
                a[0] = a[0] xor RC[round]
            }
        }

        fun sha3_256(m: ByteArray) = Keccak(136, 0x06).absorb(m).squeeze(32)
        fun sha3_512(m: ByteArray) = Keccak(72, 0x06).absorb(m).squeeze(64)
        fun shake128() = Keccak(168, 0x1f)
        fun shake256(m: ByteArray, n: Int) = Keccak(136, 0x1f).absorb(m).squeeze(n)
    }
}

/** BLAKE2b (RFC 7693), für Argon2. */
internal class Blake2b(private val outLen: Int) {
    private val h = IV.copyOf()
    private val buf = ByteArray(128)
    private var bufLen = 0
    private var t = 0L

    init {
        require(outLen in 1..64)
        h[0] = h[0] xor (0x01010000L or outLen.toLong())
    }

    fun update(data: ByteArray, off: Int = 0, len: Int = data.size): Blake2b {
        var o = off; var n = len
        while (n > 0) {
            if (bufLen == 128) { t += 128; compress(buf, false); bufLen = 0 }
            val take = minOf(128 - bufLen, n)
            data.copyInto(buf, bufLen, o, o + take)
            bufLen += take; o += take; n -= take
        }
        return this
    }

    fun digest(): ByteArray {
        t += bufLen
        for (i in bufLen until 128) buf[i] = 0
        compress(buf, true)
        val full = ByteArray(64)
        for (i in 0 until 8) putLe64(full, i * 8, h[i])
        return full.copyOf(outLen)
    }

    private fun compress(block: ByteArray, last: Boolean) {
        val m = LongArray(16) { le64(block, it * 8) }
        val v = LongArray(16)
        h.copyInto(v); IV.copyInto(v, 8)
        v[12] = v[12] xor t
        if (last) v[14] = v[14].inv()
        for (r in 0 until 12) {
            val s = SIGMA[r % 10]
            g(v, 0, 4, 8, 12, m[s[0]], m[s[1]]); g(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
            g(v, 2, 6, 10, 14, m[s[4]], m[s[5]]); g(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
            g(v, 0, 5, 10, 15, m[s[8]], m[s[9]]); g(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
            g(v, 2, 7, 8, 13, m[s[12]], m[s[13]]); g(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
        }
        for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
    }

    private fun g(v: LongArray, a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
        v[a] = v[a] + v[b] + x; v[d] = (v[d] xor v[a]).rotateRight(32)
        v[c] = v[c] + v[d]; v[b] = (v[b] xor v[c]).rotateRight(24)
        v[a] = v[a] + v[b] + y; v[d] = (v[d] xor v[a]).rotateRight(16)
        v[c] = v[c] + v[d]; v[b] = (v[b] xor v[c]).rotateRight(63)
    }

    companion object {
        val IV = longArrayOf(
            0x6a09e667f3bcc908, -0x4498517a7b3558c5, 0x3c6ef372fe94f82b, -0x5ab00ac5a0e2c90f,
            0x510e527fade682d1, -0x64fa9773d4c193e1, 0x1f83d9abfb41bd6b, 0x5be0cd19137e2179,
        )
        val SIGMA = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
            intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
            intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
            intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
            intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
            intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
            intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
            intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
            intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        )

        fun hash(outLen: Int, vararg parts: ByteArray): ByteArray {
            val b = Blake2b(outLen); parts.forEach { b.update(it) }; return b.digest()
        }
    }
}
