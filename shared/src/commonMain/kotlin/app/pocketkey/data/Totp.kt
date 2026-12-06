package app.pocketkey.data

import app.pocketkey.crypto.Crypto
import app.pocketkey.crypto.engine
import app.pocketkey.crypto.putBe64

/** Zeitbasierte Einmalcodes (TOTP, RFC 6238) für die Zwei-Faktor-Anmeldung. */
data class Totp(val secret: ByteArray, val digits: Int = 6, val period: Int = 30, val algorithm: String = "SHA1", val issuer: String = "", val account: String = "") {
    fun code(nowMs: Long): String {
        val counter = (nowMs / 1000) / period
        val msg = ByteArray(8).also { putBe64(it, 0, counter) }
        val h = when (algorithm) {
            "SHA256" -> engine.hmacSha256(secret, msg)
            "SHA512" -> engine.hmacSha512(secret, msg)
            else -> engine.hmacSha1(secret, msg)
        }
        val o = h[h.size - 1].toInt() and 0x0f
        val bin = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
        var mod = 1; repeat(digits) { mod *= 10 }
        return (bin % mod).toString().padStart(digits, '0')
    }

    fun secondsLeft(nowMs: Long) = period - ((nowMs / 1000) % period).toInt()

    override fun equals(other: Any?) = other is Totp && secret.contentEquals(other.secret) && digits == other.digits && period == other.period && algorithm == other.algorithm
    override fun hashCode() = secret.contentHashCode()

    companion object {
        /** otpauth://totp/...?secret=... oder nacktes Base32-Geheimnis. null wenn ungültig. */
        fun parse(s: String): Totp? {
            val t = s.trim()
            if (t.isEmpty()) return null
            if (t.startsWith("otpauth://", ignoreCase = true)) {
                if (!t.substring(10).startsWith("totp/", ignoreCase = true)) return null
                val label = decode(t.substring(15).substringBefore('?'))
                val q = t.substringAfter('?', "").split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].lowercase() to decode(it[1]) } }.toMap()
                val secret = q["secret"]?.let { Crypto.fromBase32(it) }?.takeIf { it.isNotEmpty() } ?: return null
                val digits = q["digits"]?.toIntOrNull()?.takeIf { it in 6..8 } ?: 6
                val period = q["period"]?.toIntOrNull()?.takeIf { it in 10..300 } ?: 30
                val alg = q["algorithm"]?.uppercase()?.takeIf { it in setOf("SHA1", "SHA256", "SHA512") } ?: "SHA1"
                val issuer = q["issuer"] ?: label.substringBefore(':', "")
                return Totp(secret, digits, period, alg, issuer, label.substringAfter(':').trim())
            }
            val secret = Crypto.fromBase32(t)?.takeIf { it.size >= 10 } ?: return null
            return Totp(secret)
        }

        private fun decode(s: String): String {
            val out = ArrayList<Byte>(); var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '%' && i + 2 < s.length + 0 && i + 2 <= s.length - 1) {
                    val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (v != null) { out.add(v.toByte()); i += 3; continue }
                }
                if (c == '+') out.add(' '.code.toByte()) else c.toString().encodeToByteArray().forEach { out.add(it) }
                i++
            }
            return out.toByteArray().decodeToString()
        }
    }
}
