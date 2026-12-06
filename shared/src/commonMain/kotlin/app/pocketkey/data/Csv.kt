package app.pocketkey.data

/**
 * Import aus anderen Passwort-Managern (CSV-Export von KeePass/KeePassXC, Bitwarden, 1Password, Chrome/Edge,
 * Firefox, Proton Pass …) und Export im KeePassXC-Format. Spalten werden über ihre Namen erkannt.
 */
object Csv {
    fun parse(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>(); val cell = StringBuilder(); var q = false; var i = 0
        val t = text.removePrefix("﻿")
        val sep = detectSep(t)
        while (i < t.length) {
            val c = t[i]
            if (q) {
                if (c == '"') { if (i + 1 < t.length && t[i + 1] == '"') { cell.append('"'); i++ } else q = false } else cell.append(c)
            } else when (c) {
                '"' -> q = true
                sep -> { row.add(cell.toString()); cell.clear() }
                '\r' -> {}
                '\n' -> { row.add(cell.toString()); cell.clear(); if (row.any { it.isNotEmpty() }) rows.add(row); row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        row.add(cell.toString()); if (row.any { it.isNotEmpty() }) rows.add(row)
        return rows
    }

    private fun detectSep(t: String): Char {
        val first = t.lineSequence().firstOrNull() ?: return ','
        return listOf(',', ';', '\t').maxBy { s -> first.count { it == s } }
    }

    private val TITLE = listOf("title", "name", "titel", "account", "item name")
    private val USER = listOf("username", "login_username", "user", "login", "benutzername", "benutzer", "email", "e-mail")
    private val PASS = listOf("password", "login_password", "passwort", "kennwort", "pass")
    private val URL = listOf("url", "login_uri", "website", "uri", "web site", "urls", "adresse")
    private val NOTES = listOf("notes", "note", "notizen", "notiz", "comments", "extra")
    private val TOTP = listOf("totp", "login_totp", "otpauth", "otp", "one-time password", "2fa")
    private val GROUP = listOf("group", "folder", "gruppe", "ordner", "vault", "category")
    private val FAV = listOf("favorite", "favourite", "favorit")
    private val TYPE = listOf("type")

    /** Liefert erkannte Einträge; wirft, wenn keine Passwort- oder Titelspalte gefunden wurde. */
    fun import(text: String): List<Entry> {
        val rows = parse(text)
        if (rows.size < 2) return emptyList()
        val head = rows[0].map { it.trim().lowercase() }
        fun col(names: List<String>) = names.firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } } ?: -1
        val cT = col(TITLE); val cU = col(USER); val cP = col(PASS); val cUrl = col(URL); val cN = col(NOTES); val cO = col(TOTP)
        val cG = col(GROUP); val cF = col(FAV); val cType = col(TYPE)
        require(cP >= 0 || cT >= 0) { "Keine Spalten für Titel/Passwort gefunden" }
        val used = setOf(cT, cU, cP, cUrl, cN, cO, cG, cF, cType)
        return rows.drop(1).mapNotNull { r ->
            fun v(i: Int) = if (i >= 0 && i < r.size) r[i].trim() else ""
            val url = v(cUrl)
            val title = v(cT).ifEmpty { url.substringAfter("://").substringBefore('/').removePrefix("www.") }.ifEmpty { v(cU) }
            if (title.isEmpty() && v(cP).isEmpty()) return@mapNotNull null
            val extra = r.indices.filter { it !in used && it < head.size && r[it].isNotBlank() }.map { Field(rows[0][it].trim(), r[it], hidden = false) }
            val isNote = v(cType).equals("note", true) || v(cType).equals("securenote", true)
            Entry(
                type = if (isNote) EntryType.NOTE else EntryType.LOGIN,
                title = title, username = v(cU), password = v(cP),
                urls = url.split('\n', ' ').map { it.trim() }.filter { it.isNotEmpty() },
                totp = v(cO), notes = v(cN), folder = v(cG).removePrefix("Root/").removePrefix("Root").trim('/'),
                favorite = v(cF) in setOf("1", "true", "yes", "ja"),
                fields = extra.take(20),
            )
        }
    }

    private fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    /** KeePassXC-kompatibles CSV (Klartext! nur auf ausdrücklichen Wunsch). */
    fun export(entries: List<Entry>): String {
        val sb = StringBuilder()
        sb.append(listOf("Group", "Title", "Username", "Password", "URL", "Notes", "TOTP").joinToString(",") { esc(it) }).append("\r\n")
        for (e in entries) {
            val notes = buildString {
                append(e.notes)
                for (f in e.fields) { if (isNotEmpty()) append('\n'); append(f.name).append(": ").append(f.value) }
            }
            sb.append(listOf(e.folder.ifEmpty { "Root" }, e.title, e.username, e.password, e.urls.joinToString(" "), notes, e.totp).joinToString(",") { esc(it) }).append("\r\n")
        }
        return sb.toString()
    }
}
