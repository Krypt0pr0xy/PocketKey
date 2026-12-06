package app.pocketkey.data

import app.pocketkey.crypto.Crypto
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow

/** Passwort- und Passphrasen-Generator (kryptografischer Zufall, gleichverteilt ohne Modulo-Verzerrung). */
object Generator {
    const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val DIGITS = "0123456789"
    const val SYMBOLS = "!#$%&*+-./:;<=>?@^_~()[]{}"
    private const val AMBIGUOUS = "Il1O0o|`'\""

    private fun sets(o: GenOptions): List<String> = buildList {
        fun f(s: String) = if (o.noAmbiguous) s.filter { it !in AMBIGUOUS } else s
        if (o.lower) add(f(LOWER)); if (o.upper) add(f(UPPER)); if (o.digits) add(f(DIGITS)); if (o.symbols) add(f(SYMBOLS))
        if (isEmpty()) add(f(LOWER))
    }

    fun generate(o: GenOptions): String = if (o.passphrase) passphrase(o) else password(o)

    /** Jede gewählte Zeichenklasse kommt mindestens einmal vor; Position zufällig. */
    fun password(o: GenOptions): String {
        val s = sets(o)
        val len = o.length.coerceIn(maxOf(4, s.size), 128)
        val all = s.joinToString("")
        while (true) {
            val chars = CharArray(len) { all[Crypto.uniform(all.length)] }
            if (s.all { set -> chars.any { it in set } }) return chars.concatToString()
        }
    }

    fun passphrase(o: GenOptions): String {
        val w = Words.list
        val n = o.words.coerceIn(3, 20)
        val parts = MutableList(n) { val x = w[Crypto.uniform(w.size)]; if (o.capitalize) x.replaceFirstChar { it.uppercase() } else x }
        if (o.addNumber) { val i = Crypto.uniform(n); parts[i] = parts[i] + Crypto.uniform(10) }
        return parts.joinToString(o.separator)
    }

    /** Entropie (Bit) eines mit [o] erzeugten Passworts. */
    fun entropy(o: GenOptions): Double = if (o.passphrase) {
        o.words.coerceIn(3, 20) * log2(Words.list.size.toDouble()) + (if (o.addNumber) log2(10.0 * o.words) else 0.0)
    } else o.length.coerceIn(4, 128) * log2(sets(o).joinToString("").length.toDouble())
}

/** Schätzung der Passwortstärke 0 (sehr schwach) … 4 (sehr stark), ohne Netz. */
object Strength {
    private val common = setOf(
        "123456", "password", "passwort", "12345678", "qwertz", "qwerty", "123456789", "12345", "1234", "111111", "1234567", "dragon",
        "123123", "baseball", "abc123", "football", "monkey", "letmein", "696969", "shadow", "master", "666666", "qwertyuiop", "123321",
        "mustang", "1234567890", "michael", "654321", "superman", "1qaz2wsx", "7777777", "121212", "000000", "qazwsx", "123qwe", "killer",
        "trustno1", "jordan", "jennifer", "zxcvbnm", "asdfgh", "hunter", "buster", "soccer", "harley", "batman", "andrew", "tigger",
        "sunshine", "iloveyou", "2000", "charlie", "robert", "thomas", "hockey", "ranger", "daniel", "starwars", "klaster", "112233",
        "george", "computer", "michelle", "jessica", "pepper", "1111", "zxcvbn", "555555", "11111111", "131313", "freedom", "777777",
        "pass", "maggie", "159753", "aaaaaa", "ginger", "princess", "joshua", "cheese", "amanda", "summer", "love", "ashley", "nicole",
        "chelsea", "biteme", "matthew", "access", "yankees", "987654321", "dallas", "austin", "thunder", "taylor", "matrix", "hallo",
        "hallo123", "schatz", "fussball", "schalke04", "geheim", "admin", "admin123", "willkommen", "welcome", "login", "test", "test123",
    )

    fun bits(pw: String): Double {
        if (pw.isEmpty()) return 0.0
        val lower = pw.lowercase()
        if (lower in common || lower.trimEnd { it.isDigit() || it == '!' } in common) return 8.0
        // Passphrase aus der Wortliste?
        val parts = pw.split('-', ' ', '_', '.', '+').filter { it.isNotEmpty() }
        if (parts.size >= 3) {
            val set = Words.list.toHashSet()
            val known = parts.count { it.lowercase().trimEnd { c -> c.isDigit() } in set }
            if (known == parts.size) return parts.size * 12.9 + (if (pw.any { it.isDigit() }) log2(10.0 * parts.size) else 0.0)
        }
        var pool = 0
        if (pw.any { it.isLowerCase() }) pool += 26
        if (pw.any { it.isUpperCase() }) pool += 26
        if (pw.any { it.isDigit() }) pool += 10
        if (pw.any { !it.isLetterOrDigit() && it.code < 128 }) pool += 33
        if (pw.any { it.code >= 128 }) pool += 100
        // Wiederholungen und Folgen zählen kaum
        var effective = 0.0
        for (i in pw.indices) {
            val c = pw[i]
            val rep = i > 0 && pw[i - 1] == c
            val seq = i > 0 && (c.code - pw[i - 1].code).let { it == 1 || it == -1 }
            effective += if (rep || seq) 0.25 else 1.0
        }
        val distinct = pw.toSet().size.toDouble()
        val perChar = log2(maxOf(pool, 2).toDouble())
        return minOf(effective * perChar, distinct.pow(1.0) * perChar * 1.5)
    }

    fun score(pw: String): Int {
        val b = bits(pw)
        return when {
            b < 28 -> 0
            b < 40 -> 1
            b < 60 -> 2
            b < 80 -> 3
            else -> 4
        }
    }

    val labels = listOf("Sehr schwach", "Schwach", "Mittel", "Stark", "Sehr stark")

    /** Ungefähre Zeit zum Erraten bei 10^10 Versuchen/s (Offline-Angriff auf schwach gehashte Daten). */
    fun crackTime(bits: Double): String {
        val secs = 2.0.pow(bits - 1) / 1e10
        return when {
            secs < 1 -> "sofort"
            secs < 3600 -> "${(secs / 60).toInt().coerceAtLeast(1)} Minuten"
            secs < 86400 * 2 -> "${(secs / 3600).toInt()} Stunden"
            secs < 86400 * 365 * 2 -> "${(secs / 86400).toInt()} Tage"
            secs < 86400 * 365 * 1e6 -> "${(secs / 86400 / 365).toLong()} Jahre"
            else -> "Milliarden Jahre"
        }
    }

    @Suppress("unused") private fun ln2() = ln(2.0)
}
