package app.pocketkey.crypto

/** Höhere Bausteine auf Basis von [engine]. */
object Crypto {
    fun random(n: Int) = engine.random(n)
    fun sha256(vararg parts: ByteArray) = engine.sha256(concat(*parts))
    fun hmac(key: ByteArray, vararg parts: ByteArray) = engine.hmacSha256(key, concat(*parts))

    /** HKDF-SHA256 (RFC 5869). */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, len: Int): ByteArray {
        require(len in 1..255 * 32)
        val prk = engine.hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = ByteArray(len)
        var t = ByteArray(0); var o = 0; var i = 1
        val inf = info.encodeToByteArray()
        while (o < len) {
            t = engine.hmacSha256(prk, concat(t, inf, byteArrayOf(i.toByte())))
            val n = minOf(32, len - o); t.copyInto(out, o, 0, n); o += n; i++
        }
        prk.wipe(); t.wipe()
        return out
    }

    const val XNONCE = 24
    const val TAG = 16

    /**
     * XChaCha20-Poly1305: 192-Bit-Zufallsnonce (keine Wiederholungsgefahr), Ergebnis = Nonce ‖ Chiffrat ‖ Tag.
     * Symmetrisch mit 256-Bit-Schlüssel: auch gegen Quantenrechner sicher (Grover → 128 Bit).
     */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(key.size == 32)
        val nonce = random(XNONCE)
        val sub = ChaCha.hchacha(key, nonce.copyOf(16))
        val n12 = ByteArray(12).also { nonce.copyInto(it, 4, 16, 24) }
        val ct = engine.chachaSeal(sub, n12, plain, aad)
        sub.wipe()
        return nonce + ct
    }

    /** Umkehrung von [seal]; null wenn manipuliert oder falscher Schlüssel. */
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray? {
        require(key.size == 32)
        if (sealed.size < XNONCE + TAG) return null
        val sub = ChaCha.hchacha(key, sealed.copyOf(16))
        val n12 = ByteArray(12).also { sealed.copyInto(it, 4, 16, 24) }
        val r = engine.chachaOpen(sub, n12, sealed.copyOfRange(XNONCE, sealed.size), aad)
        sub.wipe()
        return r
    }

    // ---------- Base32 / Base64 ----------
    private const val B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun toBase32(b: ByteArray): String {
        val sb = StringBuilder(); var buf = 0; var bits = 0
        for (x in b) {
            buf = (buf shl 8) or (x.toInt() and 0xff); bits += 8
            while (bits >= 5) { sb.append(B32[(buf shr (bits - 5)) and 31]); bits -= 5 }
            buf = buf and ((1 shl bits) - 1)
        }
        if (bits > 0) sb.append(B32[(buf shl (5 - bits)) and 31])
        return sb.toString()
    }

    /** Base32 (RFC 4648), ignoriert Leerzeichen/Bindestriche/=, null bei ungültigen Zeichen. */
    fun fromBase32(s: String): ByteArray? {
        val clean = s.uppercase().filter { it !in " -=\t\n" }
        val out = ArrayList<Byte>(); var buf = 0; var bits = 0
        for (c in clean) {
            val v = B32.indexOf(c); if (v < 0) return null
            buf = (buf shl 5) or v; bits += 5
            if (bits >= 8) { out.add((buf shr (bits - 8)).toByte()); bits -= 8; buf = buf and ((1 shl bits) - 1) }
        }
        return out.toByteArray()
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun b64(b: ByteArray): String = kotlin.io.encoding.Base64.Default.encode(b)
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun unb64(s: String): ByteArray = kotlin.io.encoding.Base64.Default.decode(s)
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun b64url(b: ByteArray): String = kotlin.io.encoding.Base64.UrlSafe.encode(b).trimEnd('=')
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun unb64url(s: String): ByteArray = kotlin.io.encoding.Base64.UrlSafe.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT_OPTIONAL).decode(s)

    /** Zufällige Zahl 0 until [bound] ohne Modulo-Verzerrung (Passwortgenerator). */
    fun uniform(bound: Int): Int {
        require(bound > 0)
        val limit = (0x100000000L / bound) * bound
        while (true) {
            val b = random(4)
            val v = (le32(b, 0).toLong() and 0xffffffffL)
            if (v < limit) return (v % bound).toInt()
        }
    }

    /** 256 Bit als lesbarer Code in 4er-Gruppen + 2 Prüfbytes (Wiederherstellungsschlüssel). */
    fun groupedCode(key: ByteArray): String {
        val chk = sha256(key).copyOf(2)
        return toBase32(key + chk).chunked(4).joinToString("-")
    }

    fun parseGroupedCode(code: String, keyLen: Int = 32): ByteArray? {
        val b = fromBase32(code) ?: return null
        if (b.size < keyLen + 2) return null
        val key = b.copyOf(keyLen)
        return if (ctEquals(sha256(key).copyOf(2), b.copyOfRange(keyLen, keyLen + 2))) key else null
    }
}
