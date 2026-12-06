package app.pocketkey.crypto

/** ChaCha20, HChaCha20, Poly1305 und ChaCha20-Poly1305 (RFC 8439) in reinem Kotlin (konstante Laufzeit, nur ARX). */
internal object ChaCha {
    private val SIGMA = intArrayOf(0x61707865, 0x3320646e, 0x79622d32, 0x6b206574)

    private fun qr(s: IntArray, a: Int, b: Int, c: Int, d: Int) {
        s[a] += s[b]; s[d] = (s[d] xor s[a]).rotateLeft(16)
        s[c] += s[d]; s[b] = (s[b] xor s[c]).rotateLeft(12)
        s[a] += s[b]; s[d] = (s[d] xor s[a]).rotateLeft(8)
        s[c] += s[d]; s[b] = (s[b] xor s[c]).rotateLeft(7)
    }

    private fun rounds(s: IntArray) {
        for (i in 0 until 10) {
            qr(s, 0, 4, 8, 12); qr(s, 1, 5, 9, 13); qr(s, 2, 6, 10, 14); qr(s, 3, 7, 11, 15)
            qr(s, 0, 5, 10, 15); qr(s, 1, 6, 11, 12); qr(s, 2, 7, 8, 13); qr(s, 3, 4, 9, 14)
        }
    }

    private fun init(key: ByteArray, counter: Int, nonce: ByteArray): IntArray {
        val s = IntArray(16)
        SIGMA.copyInto(s)
        for (i in 0 until 8) s[4 + i] = le32(key, i * 4)
        s[12] = counter
        for (i in 0 until 3) s[13 + i] = le32(nonce, i * 4)
        return s
    }

    fun block(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        val s0 = init(key, counter, nonce)
        val s = s0.copyOf()
        rounds(s)
        val out = ByteArray(64)
        for (i in 0 until 16) putLe32(out, i * 4, s[i] + s0[i])
        return out
    }

    fun xor(key: ByteArray, counter: Int, nonce: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        var ctr = counter
        var o = 0
        while (o < data.size) {
            val ks = block(key, ctr++, nonce)
            val n = minOf(64, data.size - o)
            for (i in 0 until n) out[o + i] = (data[o + i].toInt() xor ks[i].toInt()).toByte()
            o += n
        }
        return out
    }

    /** HChaCha20: leitet aus Schlüssel + 16-Byte-Nonce einen Unterschlüssel ab (für XChaCha20). */
    fun hchacha(key: ByteArray, nonce16: ByteArray): ByteArray {
        require(key.size == 32 && nonce16.size == 16)
        val s = IntArray(16)
        SIGMA.copyInto(s)
        for (i in 0 until 8) s[4 + i] = le32(key, i * 4)
        for (i in 0 until 4) s[12 + i] = le32(nonce16, i * 4)
        rounds(s)
        val out = ByteArray(32)
        for (i in 0 until 4) { putLe32(out, i * 4, s[i]); putLe32(out, 16 + i * 4, s[12 + i]) }
        return out
    }

    fun poly1305(key: ByteArray, msg: ByteArray): ByteArray {
        val m26 = 0x3ffffffL
        fun w(o: Int) = le32(key, o).toLong() and 0xffffffffL
        val r0 = w(0) and 0x3ffffff
        val r1 = (w(3) ushr 2) and 0x3ffff03
        val r2 = (w(6) ushr 4) and 0x3ffc0ff
        val r3 = (w(9) ushr 6) and 0x3f03fff
        val r4 = (w(12) ushr 8) and 0x00fffff
        val s1 = r1 * 5; val s2 = r2 * 5; val s3 = r3 * 5; val s4 = r4 * 5
        var h0 = 0L; var h1 = 0L; var h2 = 0L; var h3 = 0L; var h4 = 0L
        val blk = ByteArray(17)
        var off = 0
        while (off < msg.size) {
            val n = minOf(16, msg.size - off)
            blk.fill(0)
            msg.copyInto(blk, 0, off, off + n)
            val hibit: Long
            if (n == 16) hibit = 1L shl 24 else { blk[n] = 1; hibit = 0 }
            fun mw(o: Int) = le32(blk, o).toLong() and 0xffffffffL
            h0 += mw(0) and m26
            h1 += (mw(3) ushr 2) and m26
            h2 += (mw(6) ushr 4) and m26
            h3 += (mw(9) ushr 6) and m26
            h4 += (mw(12) ushr 8) or hibit
            val d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1
            var d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2
            var d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3
            var d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4
            var d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0
            var c = d0 ushr 26; h0 = d0 and m26
            d1 += c; c = d1 ushr 26; h1 = d1 and m26
            d2 += c; c = d2 ushr 26; h2 = d2 and m26
            d3 += c; c = d3 ushr 26; h3 = d3 and m26
            d4 += c; c = d4 ushr 26; h4 = d4 and m26
            h0 += c * 5; c = h0 ushr 26; h0 = h0 and m26
            h1 += c
            off += n
        }
        var c = h1 ushr 26; h1 = h1 and m26
        h2 += c; c = h2 ushr 26; h2 = h2 and m26
        h3 += c; c = h3 ushr 26; h3 = h3 and m26
        h4 += c; c = h4 ushr 26; h4 = h4 and m26
        h0 += c * 5; c = h0 ushr 26; h0 = h0 and m26
        h1 += c
        var g0 = h0 + 5; c = g0 ushr 26; g0 = g0 and m26
        var g1 = h1 + c; c = g1 ushr 26; g1 = g1 and m26
        var g2 = h2 + c; c = g2 ushr 26; g2 = g2 and m26
        var g3 = h3 + c; c = g3 ushr 26; g3 = g3 and m26
        var g4 = h4 + c - (1L shl 26)
        val mask = (g4 ushr 63) - 1   // h >= p: g wählen (mask = -1), sonst h
        g0 = g0 and mask; g1 = g1 and mask; g2 = g2 and mask; g3 = g3 and mask; g4 = g4 and mask
        val nm = mask.inv()
        h0 = (h0 and nm) or g0; h1 = (h1 and nm) or g1; h2 = (h2 and nm) or g2; h3 = (h3 and nm) or g3; h4 = (h4 and nm) or g4
        val f0 = (h0 or (h1 shl 26)) and 0xffffffffL
        val f1 = ((h1 ushr 6) or (h2 shl 20)) and 0xffffffffL
        val f2 = ((h2 ushr 12) or (h3 shl 14)) and 0xffffffffL
        val f3 = ((h3 ushr 18) or (h4 shl 8)) and 0xffffffffL
        var f = f0 + w(16); val o0 = f and 0xffffffffL
        f = f1 + w(20) + (f ushr 32); val o1 = f and 0xffffffffL
        f = f2 + w(24) + (f ushr 32); val o2 = f and 0xffffffffL
        f = f3 + w(28) + (f ushr 32); val o3 = f and 0xffffffffL
        val tag = ByteArray(16)
        putLe32(tag, 0, o0.toInt()); putLe32(tag, 4, o1.toInt()); putLe32(tag, 8, o2.toInt()); putLe32(tag, 12, o3.toInt())
        return tag
    }

    private fun macData(aad: ByteArray, ct: ByteArray, ctLen: Int): ByteArray {
        fun pad(n: Int) = (16 - n % 16) % 16
        val out = ByteArray(aad.size + pad(aad.size) + ctLen + pad(ctLen) + 16)
        aad.copyInto(out)
        var o = aad.size + pad(aad.size)
        ct.copyInto(out, o, 0, ctLen); o += ctLen + pad(ctLen)
        putLe64(out, o, aad.size.toLong()); putLe64(out, o + 8, ctLen.toLong())
        return out
    }

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == 32 && nonce.size == 12)
        val polyKey = block(key, 0, nonce).copyOf(32)
        val ct = xor(key, 1, nonce, plain)
        val tag = poly1305(polyKey, macData(aad, ct, ct.size))
        polyKey.wipe()
        return ct + tag
    }

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
        require(key.size == 32 && nonce.size == 12)
        if (sealed.size < 16) return null
        val ctLen = sealed.size - 16
        val polyKey = block(key, 0, nonce).copyOf(32)
        val tag = poly1305(polyKey, macData(aad, sealed, ctLen))
        polyKey.wipe()
        if (!ctEquals(tag, sealed.copyOfRange(ctLen, sealed.size))) return null
        return xor(key, 1, nonce, sealed.copyOf(ctLen))
    }
}
