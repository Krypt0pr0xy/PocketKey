package app.pocketkey.crypto

/**
 * Argon2id v1.3 (RFC 9106) in reinem Kotlin, für iOS. Speicherhart: braucht [memKiB] KiB Arbeitsspeicher.
 * Auf Android/PC wird BouncyCastle verwendet; beide Implementierungen werden gegeneinander getestet.
 */
internal object Argon2 {
    private const val SYNC_POINTS = 4
    private const val QWORDS = 128   // 1 KiB-Block = 128 × 64 Bit

    fun argon2id(pwd: ByteArray, salt: ByteArray, memKiB: Int, t: Int, p: Int, tagLen: Int, secret: ByteArray = ByteArray(0), ad: ByteArray = ByteArray(0)): ByteArray {
        require(p in 1..255 && t >= 1 && tagLen >= 4 && memKiB >= 8 * p && salt.size >= 8)
        val h0in = concat(
            le(p), le(tagLen), le(memKiB), le(t), le(0x13), le(2),
            le(pwd.size), pwd, le(salt.size), salt, le(secret.size), secret, le(ad.size), ad,
        )
        val h0 = Blake2b.hash(64, h0in)
        h0in.wipe()
        val mBlocks = 4 * p * (memKiB / (4 * p))
        val laneLen = mBlocks / p
        val segLen = laneLen / SYNC_POINTS
        val mem = Array(mBlocks) { LongArray(QWORDS) }
        for (l in 0 until p) {
            for (j in 0..1) {
                val b = hPrime(1024, concat(h0, le(j), le(l)))
                for (k in 0 until QWORDS) mem[l * laneLen + j][k] = le64(b, k * 8)
                b.wipe()
            }
        }
        h0.wipe()
        val addr = LongArray(QWORDS); val input = LongArray(QWORDS); val zero = LongArray(QWORDS); val tmp = LongArray(QWORDS)
        for (pass in 0 until t) {
            for (slice in 0 until SYNC_POINTS) {
                for (lane in 0 until p) {
                    val dataIndep = pass == 0 && slice < SYNC_POINTS / 2
                    if (dataIndep) {
                        input.fill(0)
                        input[0] = pass.toLong(); input[1] = lane.toLong(); input[2] = slice.toLong()
                        input[3] = mBlocks.toLong(); input[4] = t.toLong(); input[5] = 2
                    }
                    val start = if (pass == 0 && slice == 0) 2 else 0
                    if (dataIndep && start == 2) nextAddresses(addr, input, zero, tmp)
                    var cur = lane * laneLen + slice * segLen + start
                    var prev = if (cur % laneLen == 0) cur + laneLen - 1 else cur - 1
                    for (idx in start until segLen) {
                        if (cur % laneLen == 1) prev = cur - 1
                        val rnd: Long = if (dataIndep) {
                            if (idx % QWORDS == 0) nextAddresses(addr, input, zero, tmp)
                            addr[idx % QWORDS]
                        } else mem[prev][0]
                        val j1 = rnd and 0xffffffffL
                        val j2 = rnd ushr 32
                        val refLane = if (pass == 0 && slice == 0) lane else (j2 % p).toInt()
                        val sameLane = refLane == lane
                        val area: Long = if (pass == 0) {
                            if (slice == 0) (idx - 1).toLong()
                            else if (sameLane) (slice * segLen + idx - 1).toLong()
                            else (slice * segLen + if (idx == 0) -1 else 0).toLong()
                        } else {
                            if (sameLane) (laneLen - segLen + idx - 1).toLong()
                            else (laneLen - segLen + if (idx == 0) -1 else 0).toLong()
                        }
                        var rel = (j1 * j1) ushr 32
                        rel = area - 1 - ((area * rel) ushr 32)
                        val startPos = if (pass != 0 && slice != SYNC_POINTS - 1) (slice + 1) * segLen else 0
                        val abs = ((startPos + rel) % laneLen).toInt()
                        val ref = refLane * laneLen + abs
                        fill(mem[prev], mem[ref], mem[cur], withXor = pass != 0, tmp)
                        prev = cur; cur++
                    }
                }
            }
        }
        val c = LongArray(QWORDS)
        for (l in 0 until p) { val last = mem[l * laneLen + laneLen - 1]; for (k in 0 until QWORDS) c[k] = c[k] xor last[k] }
        val cb = ByteArray(1024)
        for (k in 0 until QWORDS) putLe64(cb, k * 8, c[k])
        val tag = hPrime(tagLen, cb)
        for (b in mem) b.fill(0)
        cb.wipe()
        return tag
    }

    private fun le(v: Int) = ByteArray(4).also { putLe32(it, 0, v) }

    private fun nextAddresses(addr: LongArray, input: LongArray, zero: LongArray, tmp: LongArray) {
        input[6]++
        g(zero, input, tmp, false)
        g(zero, tmp.copyOf(), addr, false)
    }

    private fun fill(prev: LongArray, ref: LongArray, out: LongArray, withXor: Boolean, @Suppress("UNUSED_PARAMETER") tmp: LongArray) {
        if (withXor) {
            val n = LongArray(QWORDS)
            g(prev, ref, n, false)
            for (k in 0 until QWORDS) out[k] = out[k] xor n[k]
        } else g(prev, ref, out, false)
    }

    /** Kompressionsfunktion G: R = X ⊕ Y, P auf Zeilen und Spalten, Ergebnis = P(R) ⊕ R. */
    private fun g(x: LongArray, y: LongArray, out: LongArray, @Suppress("UNUSED_PARAMETER") unused: Boolean) {
        val r = LongArray(QWORDS) { x[it] xor y[it] }
        val z = r.copyOf()
        for (i in 0 until 8) {
            val b = i * 16
            p(z, b, b + 1, b + 2, b + 3, b + 4, b + 5, b + 6, b + 7, b + 8, b + 9, b + 10, b + 11, b + 12, b + 13, b + 14, b + 15)
        }
        for (i in 0 until 8) {
            val b = i * 2
            p(z, b, b + 1, b + 16, b + 17, b + 32, b + 33, b + 48, b + 49, b + 64, b + 65, b + 80, b + 81, b + 96, b + 97, b + 112, b + 113)
        }
        for (k in 0 until QWORDS) out[k] = z[k] xor r[k]
    }

    private fun p(v: LongArray, v0: Int, v1: Int, v2: Int, v3: Int, v4: Int, v5: Int, v6: Int, v7: Int, v8: Int, v9: Int, v10: Int, v11: Int, v12: Int, v13: Int, v14: Int, v15: Int) {
        gb(v, v0, v4, v8, v12); gb(v, v1, v5, v9, v13); gb(v, v2, v6, v10, v14); gb(v, v3, v7, v11, v15)
        gb(v, v0, v5, v10, v15); gb(v, v1, v6, v11, v12); gb(v, v2, v7, v8, v13); gb(v, v3, v4, v9, v14)
    }

    private fun fBlaMka(x: Long, y: Long): Long = x + y + 2 * (x and 0xffffffffL) * (y and 0xffffffffL)

    private fun gb(v: LongArray, a: Int, b: Int, c: Int, d: Int) {
        v[a] = fBlaMka(v[a], v[b]); v[d] = (v[d] xor v[a]).rotateRight(32)
        v[c] = fBlaMka(v[c], v[d]); v[b] = (v[b] xor v[c]).rotateRight(24)
        v[a] = fBlaMka(v[a], v[b]); v[d] = (v[d] xor v[a]).rotateRight(16)
        v[c] = fBlaMka(v[c], v[d]); v[b] = (v[b] xor v[c]).rotateRight(63)
    }

    /** Hashfunktion H' mit variabler Ausgabelänge. */
    fun hPrime(outLen: Int, x: ByteArray): ByteArray {
        val lenB = le(outLen)
        if (outLen <= 64) return Blake2b.hash(outLen, lenB, x)
        val out = ByteArray(outLen)
        val r = (outLen + 31) / 32 - 2
        var v = Blake2b.hash(64, lenB, x)
        v.copyInto(out, 0, 0, 32)
        for (i in 1 until r) {
            v = Blake2b.hash(64, v)
            v.copyInto(out, i * 32, 0, 32)
        }
        val last = Blake2b.hash(outLen - 32 * r, v)
        last.copyInto(out, 32 * r)
        return out
    }
}
