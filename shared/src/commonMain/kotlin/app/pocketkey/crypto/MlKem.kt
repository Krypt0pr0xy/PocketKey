package app.pocketkey.crypto

/**
 * ML-KEM-768 (FIPS 203) in reinem Kotlin, für iOS. Auf Android/PC wird BouncyCastle verwendet;
 * beide werden in den Tests gegenseitig ver- und entkapselt (Interoperabilität = Korrektheit).
 * Division durch q nur über Multiplikation (keine datenabhängige Laufzeit, vgl. "KyberSlash").
 */
internal object MlKem {
    const val N = 256
    const val Q = 3329
    const val K = 3
    private const val ETA1 = 2
    private const val ETA2 = 2
    private const val DU = 10
    private const val DV = 4
    const val EK_LEN = 384 * K + 32          // 1184
    const val DK_LEN = 768 * K + 96          // 2400
    const val CT_LEN = 32 * (DU * K + DV)    // 1088

    private val ZETAS = IntArray(128)
    private val GAMMAS = IntArray(128)

    init {
        fun bitrev7(x: Int): Int { var r = 0; for (i in 0 until 7) if ((x shr i) and 1 == 1) r = r or (1 shl (6 - i)); return r }
        fun pow(b: Int, e: Int): Int { var r = 1L; var bb = b.toLong(); var ee = e; while (ee > 0) { if (ee and 1 == 1) r = r * bb % Q; bb = bb * bb % Q; ee = ee shr 1 }; return r.toInt() }
        for (i in 0 until 128) { ZETAS[i] = pow(17, bitrev7(i)); GAMMAS[i] = pow(17, 2 * bitrev7(i) + 1) }
    }

    /** x mod q für 0 <= x < 2^31 per Barrett-Reduktion (ohne Division). */
    private fun red(x: Int): Int {
        val t = ((x.toLong() * 1290167L) ushr 32).toInt()   // ≈ x / q (kann um 1 zu klein sein)
        var r = x - t * Q
        r -= Q; r += (r shr 31) and Q                          // falls r >= q
        return r
    }

    /** floor(a / q) für 0 <= a < 2^23, exakt (siehe Test), ohne Division. */
    internal fun divQ(a: Int): Int = ((a.toLong() * 330282857L) ushr 40).toInt()

    private fun ntt(f: IntArray) {
        var i = 1
        var len = 128
        while (len >= 2) {
            var start = 0
            while (start < 256) {
                val z = ZETAS[i++]
                for (j in start until start + len) {
                    val t = red(z * f[j + len])
                    f[j + len] = red(f[j] - t + Q)
                    f[j] = red(f[j] + t)
                }
                start += 2 * len
            }
            len = len shr 1
        }
    }

    private fun invNtt(f: IntArray) {
        var i = 127
        var len = 2
        while (len <= 128) {
            var start = 0
            while (start < 256) {
                val z = ZETAS[i--]
                for (j in start until start + len) {
                    val t = f[j]
                    f[j] = red(t + f[j + len])
                    f[j + len] = red(z * red(f[j + len] - t + Q))
                }
                start += 2 * len
            }
            len = len shl 1
        }
        for (j in 0 until 256) f[j] = red(f[j] * 3303)
    }

    private fun mulNtt(f: IntArray, g: IntArray, acc: IntArray) {
        for (i in 0 until 128) {
            val a0 = f[2 * i]; val a1 = f[2 * i + 1]; val b0 = g[2 * i]; val b1 = g[2 * i + 1]
            val c0 = red(a0 * b0) + red(red(a1 * b1) * GAMMAS[i])
            val c1 = red(a0 * b1) + red(a1 * b0)
            acc[2 * i] = red(acc[2 * i] + c0)
            acc[2 * i + 1] = red(acc[2 * i + 1] + c1)
        }
    }

    private fun sampleNtt(rho: ByteArray, j: Int, i: Int): IntArray {
        val xof = Keccak.shake128().absorb(rho + byteArrayOf(j.toByte(), i.toByte()))
        val a = IntArray(256)
        var n = 0
        while (n < 256) {
            val c = xof.squeeze(3)
            val d1 = (c[0].toInt() and 0xff) + 256 * ((c[1].toInt() and 0xff) and 15)
            val d2 = ((c[1].toInt() and 0xff) shr 4) + 16 * (c[2].toInt() and 0xff)
            if (d1 < Q) a[n++] = d1
            if (d2 < Q && n < 256) a[n++] = d2
        }
        return a
    }

    private fun cbd(b: ByteArray, eta: Int): IntArray {
        val f = IntArray(256)
        fun bit(k: Int) = ((b[k shr 3].toInt() and 0xff) shr (k and 7)) and 1
        for (i in 0 until 256) {
            var x = 0; var y = 0
            for (j in 0 until eta) { x += bit(2 * i * eta + j); y += bit(2 * i * eta + eta + j) }
            f[i] = red(x - y + Q)
        }
        return f
    }

    private fun prf(s: ByteArray, b: Int, eta: Int) = Keccak.shake256(s + byteArrayOf(b.toByte()), 64 * eta)

    private fun encode(f: IntArray, d: Int, out: ByteArray, off: Int) {
        var acc = 0L; var bits = 0; var o = off
        for (i in 0 until 256) {
            acc = acc or (f[i].toLong() shl bits); bits += d
            while (bits >= 8) { out[o++] = acc.toByte(); acc = acc ushr 8; bits -= 8 }
        }
    }

    private fun decode(b: ByteArray, off: Int, d: Int): IntArray {
        val f = IntArray(256)
        var acc = 0L; var bits = 0; var o = off
        val mask = (1L shl d) - 1
        for (i in 0 until 256) {
            while (bits < d) { acc = acc or ((b[o++].toLong() and 0xff) shl bits); bits += 8 }
            f[i] = (acc and mask).toInt(); acc = acc ushr d; bits -= d
        }
        if (d == 12) for (i in 0 until 256) f[i] = red(f[i])
        return f
    }

    private fun compress(x: Int, d: Int): Int = divQ((x shl d) + Q / 2) and ((1 shl d) - 1)
    private fun decompress(y: Int, d: Int): Int = (y * Q + (1 shl (d - 1))) shr d

    private class PkeKeys(val ek: ByteArray, val dkPke: ByteArray)

    private fun matrix(rho: ByteArray) = Array(K) { i -> Array(K) { j -> sampleNtt(rho, j, i) } }

    private fun pkeKeyGen(d: ByteArray): PkeKeys {
        val g = Keccak.sha3_512(d + byteArrayOf(K.toByte()))
        val rho = g.copyOf(32); val sigma = g.copyOfRange(32, 64)
        val a = matrix(rho)
        var n = 0
        val s = Array(K) { cbd(prf(sigma, n++, ETA1), ETA1) }
        val e = Array(K) { cbd(prf(sigma, n++, ETA1), ETA1) }
        s.forEach { ntt(it) }; e.forEach { ntt(it) }
        val ek = ByteArray(EK_LEN); val dk = ByteArray(384 * K)
        for (i in 0 until K) {
            val t = e[i].copyOf()
            for (j in 0 until K) mulNtt(a[i][j], s[j], t)
            encode(t, 12, ek, 384 * i)
            encode(s[i], 12, dk, 384 * i)
        }
        rho.copyInto(ek, 384 * K)
        s.forEach { it.fill(0) }; g.wipe(); sigma.wipe()
        return PkeKeys(ek, dk)
    }

    private fun pkeEncrypt(ek: ByteArray, m: ByteArray, r: ByteArray): ByteArray {
        val t = Array(K) { decode(ek, 384 * it, 12) }
        val rho = ek.copyOfRange(384 * K, EK_LEN)
        val a = matrix(rho)
        var n = 0
        val y = Array(K) { cbd(prf(r, n++, ETA1), ETA1) }
        val e1 = Array(K) { cbd(prf(r, n++, ETA2), ETA2) }
        val e2 = cbd(prf(r, n, ETA2), ETA2)
        y.forEach { ntt(it) }
        val ct = ByteArray(CT_LEN)
        for (i in 0 until K) {
            val u = IntArray(256)
            for (j in 0 until K) mulNtt(a[j][i], y[j], u)
            invNtt(u)
            for (k in 0 until 256) u[k] = compress(red(u[k] + e1[i][k]), DU)
            encode(u, DU, ct, 32 * DU * i)
        }
        val v = IntArray(256)
        for (i in 0 until K) mulNtt(t[i], y[i], v)
        invNtt(v)
        for (k in 0 until 256) {
            val mu = decompress(((m[k shr 3].toInt() and 0xff) shr (k and 7)) and 1, 1)
            v[k] = compress(red(v[k] + e2[k] + mu), DV)
        }
        encode(v, DV, ct, 32 * DU * K)
        y.forEach { it.fill(0) }
        return ct
    }

    private fun pkeDecrypt(dk: ByteArray, ct: ByteArray): ByteArray {
        val w = decode(ct, 32 * DU * K, DV).also { for (k in 0 until 256) it[k] = decompress(it[k], DV) }
        val acc = IntArray(256)
        for (i in 0 until K) {
            val u = decode(ct, 32 * DU * i, DU)
            for (k in 0 until 256) u[k] = decompress(u[k], DU)
            ntt(u)
            mulNtt(decode(dk, 384 * i, 12), u, acc)
        }
        invNtt(acc)
        val m = ByteArray(32)
        for (k in 0 until 256) {
            val bit = compress(red(w[k] - acc[k] + Q), 1)
            m[k shr 3] = (m[k shr 3].toInt() or (bit shl (k and 7))).toByte()
        }
        return m
    }

    fun keyGen(d: ByteArray, z: ByteArray): Pair<ByteArray, ByteArray> {
        require(d.size == 32 && z.size == 32)
        val pk = pkeKeyGen(d)
        val dk = concat(pk.dkPke, pk.ek, Keccak.sha3_256(pk.ek), z)
        return dk to pk.ek
    }

    /** Eingabeprüfung nach FIPS 203 (Kapselungsschlüssel modulo q korrekt kodiert). */
    fun checkEk(ek: ByteArray): Boolean {
        if (ek.size != EK_LEN) return false
        val tmp = ByteArray(384)
        for (i in 0 until K) {
            encode(decode(ek, 384 * i, 12), 12, tmp, 0)
            if (!tmp.contentEquals(ek.copyOfRange(384 * i, 384 * (i + 1)))) return false
        }
        return true
    }

    fun encaps(ek: ByteArray, m: ByteArray): Pair<ByteArray, ByteArray> {
        require(checkEk(ek)) { "ungültiger ML-KEM-Schlüssel" }
        require(m.size == 32)
        val g = Keccak.sha3_512(m + Keccak.sha3_256(ek))
        val key = g.copyOf(32); val r = g.copyOfRange(32, 64)
        val ct = pkeEncrypt(ek, m, r)
        r.wipe(); g.wipe()
        return ct to key
    }

    fun decaps(dk: ByteArray, ct: ByteArray): ByteArray {
        require(dk.size == DK_LEN && ct.size == CT_LEN) { "ungültige ML-KEM-Länge" }
        val dkPke = dk.copyOf(384 * K)
        val ek = dk.copyOfRange(384 * K, 768 * K + 32)
        val h = dk.copyOfRange(768 * K + 32, 768 * K + 64)
        val z = dk.copyOfRange(768 * K + 64, DK_LEN)
        require(ctEquals(Keccak.sha3_256(ek), h)) { "beschädigter ML-KEM-Schlüssel" }
        val m2 = pkeDecrypt(dkPke, ct)
        val g = Keccak.sha3_512(m2 + h)
        val k2 = g.copyOf(32); val r2 = g.copyOfRange(32, 64)
        val kBar = Keccak.shake256(z + ct, 32)
        val ct2 = pkeEncrypt(ek, m2, r2)
        // Implizite Ablehnung in konstanter Zeit: bei falschem Chiffrat Pseudozufalls-Schlüssel
        var diff = 0
        for (i in ct.indices) diff = diff or (ct[i].toInt() xor ct2[i].toInt())
        val mask = ((diff or -diff) shr 31)  // 0 wenn gleich, -1 sonst
        val out = ByteArray(32) { i -> ((k2[i].toInt() and mask.inv()) or (kBar[i].toInt() and mask)).toByte() }
        dkPke.wipe(); m2.wipe(); g.wipe(); k2.wipe(); r2.wipe()
        return out
    }
}
