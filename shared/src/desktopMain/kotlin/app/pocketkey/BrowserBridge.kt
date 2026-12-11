package app.pocketkey

import app.pocketkey.crypto.Crypto
import app.pocketkey.data.Entry
import app.pocketkey.data.JsonCfg
import app.pocketkey.data.Totp
import app.pocketkey.platform.nowMillis
import app.pocketkey.platform.protectFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** Ein verbundenes Browser-Addon (nur der Hash seines Schlüssels wird gespeichert). */
@Serializable
data class BrowserClient(val id: String, val keyHash: String, val added: Long)

/**
 * Verbindung zum Browser-Addon (Brave, Chrome, Edge, Chromium).
 *
 * Weg: Addon ⇄ Native Messaging (stdin/stdout, nur für die feste Addon-ID erlaubt) ⇄ [NativeHost]
 * ⇄ TCP nur auf 127.0.0.1 mit 256-Bit-Zugangstoken (Datei nur für den Benutzer lesbar) ⇄ diese Klasse.
 *
 * Schutz:
 *  - Jedes Addon muss einmal in der App bestätigt werden (Prüfcode vergleichen), danach weist es sich mit
 *    einem 256-Bit-Schlüssel aus; gespeichert ist nur SHA-256 davon.
 *  - Nur bei entsperrtem Tresor. Passwörter nur für Einträge, deren gespeicherte Adresse zur Seite passt
 *    (gleicher Host oder Subdomain, kein Wechsel von https auf http).
 *  - Ausfüllen nur auf ausdrücklichen Klick im Addon, nie automatisch.
 */
class BrowserBridge(
    private val state: AppState,
    private val dir: File = DesktopInfo.dataDir,
    /** Bestätigung in der App ("Prüfcode ... stimmt überein?"). */
    private val confirm: (code: String) -> Boolean,
) {
    private var server: ServerSocket? = null
    private val token = Crypto.random(32)
    private val asking = AtomicBoolean(false)
    private val infoFile get() = File(dir, "browser.json")
    private val clientsFile get() = File(dir, "browser-clients.json")

    val running get() = server != null

    @Synchronized
    fun start() {
        if (server != null) return
        val s = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        server = s
        writeProtected(infoFile, """{"port":${s.localPort},"token":"${hex(token)}"}""")
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                Thread({ runCatching { handle(c) }; runCatching { c.close() } }, "browser-conn").apply { isDaemon = true }.start()
            }
        }, "browser-bridge").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        infoFile.delete()
    }

    fun clients(): List<BrowserClient> = runCatching { JsonCfg.decodeFromString<List<BrowserClient>>(clientsFile.readText()) }.getOrDefault(emptyList())
    fun removeAllClients() { clientsFile.delete() }
    private fun saveClients(l: List<BrowserClient>) = writeProtected(clientsFile, JsonCfg.encodeToString(l))

    private fun writeProtected(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(""); protectFile(tmp.path); tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        protectFile(f.path)
    }

    private fun handle(c: Socket) {
        c.soTimeout = 10 * 60_000
        c.tcpNoDelay = true
        val inp = DataInputStream(c.getInputStream().buffered())
        val out = DataOutputStream(c.getOutputStream().buffered())
        // 1. Zugangstoken
        val first = readFrame(inp) ?: return
        if (!MessageDigest.isEqual(first, hex(token).encodeToByteArray())) return
        while (true) {
            val msg = readFrame(inp) ?: return
            val reply = runCatching { answer(JsonCfg.parseToJsonElement(msg.decodeToString()).jsonObject) }
                .getOrElse { err("Ungültige Anfrage") }
            val b = reply.toString().encodeToByteArray()
            out.writeInt(b.size); out.write(b); out.flush()
        }
    }

    private fun readFrame(inp: DataInputStream): ByteArray? {
        val n = runCatching { inp.readInt() }.getOrNull() ?: return null
        if (n !in 0..MAX_FRAME) return null
        return ByteArray(n).also { inp.readFully(it) }
    }

    private fun err(msg: String, status: String = "error") = buildJsonObject { put("status", status); put("message", msg) }
    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull

    internal fun answer(req: JsonObject): JsonObject {
        val type = req.str("type") ?: return err("Typ fehlt")
        if (type == "ping") return buildJsonObject { put("status", "ok"); put("locked", !state.store.isUnlocked); put("version", DesktopInfo.versionName) }
        val client = req["client"]?.jsonObject
        val id = client?.str("id").orEmpty()
        val key = client?.str("key").orEmpty()
        if (id.length !in 8..64 || !key.matches(Regex("[0-9a-f]{64}"))) return err("Addon-Schlüssel fehlt")
        val keyHash = hex(sha256(key.encodeToByteArray()))
        val known = clients().any { it.id == id && MessageDigest.isEqual(it.keyHash.encodeToByteArray(), keyHash.encodeToByteArray()) }

        if (type == "associate") {
            if (known) return buildJsonObject { put("status", "ok") }
            if (!state.store.isUnlocked) return err("PocketKey ist gesperrt", "locked")
            if (!asking.compareAndSet(false, true)) return err("Es läuft bereits eine Anfrage", "busy")
            try {
                if (!confirm(checkCode(key))) return err("In PocketKey abgelehnt", "denied")
                saveClients(clients().filter { it.id != id } + BrowserClient(id, keyHash, nowMillis()))
                notify("Browser-Addon verbunden")
                return buildJsonObject { put("status", "ok") }
            } finally { asking.set(false) }
        }
        if (!known) return err("Addon ist nicht verbunden", "not_associated")
        if (!state.store.isUnlocked) return err("PocketKey ist gesperrt", "locked")
        val url = req.str("url") ?: return err("Adresse fehlt")
        val page = parse(url) ?: return err("Nur für http- und https-Seiten", "unsupported")

        return when (type) {
            "logins" -> {
                val list = matching(page)
                buildJsonObject {
                    put("status", "ok")
                    put("logins", buildJsonArray {
                        for ((eid, e) in list) add(buildJsonObject {
                            put("id", eid); put("title", e.title); put("username", e.username); put("totp", Totp.parse(e.totp) != null)
                        })
                    })
                }
            }
            "fill" -> {
                val eid = req.str("id") ?: return err("Eintrag fehlt")
                val e = matching(page).firstOrNull { it.first == eid }?.second ?: return err("Eintrag passt nicht zu dieser Seite", "no_match")
                notify("Login „${e.title}“ an Browser übergeben")
                buildJsonObject {
                    put("status", "ok"); put("username", e.username); put("password", e.password)
                    Totp.parse(e.totp)?.let { put("totp", it.code(nowMillis())) }
                }
            }
            else -> err("Unbekannte Anfrage")
        }
    }

    private fun notify(msg: String) { runCatching { state.scope.launch(Dispatchers.Main) { state.message = msg } } }

    /** Login-Einträge, deren Adresse zur Seite passt (nicht im Papierkorb). */
    private fun matching(page: URI): List<Pair<String, Entry>> =
        state.store.overview().filter { it.trashed == 0L }.mapNotNull { o ->
            val e = state.store.entry(o.id) ?: return@mapNotNull null
            if (e.password.isEmpty() && e.username.isEmpty()) return@mapNotNull null
            if (e.urls.any { matches(it, page) }) o.id to e else null
        }.sortedBy { it.second.title.lowercase() }

    companion object {
        const val MAX_FRAME = 1 shl 20
        const val HOST_NAME = "app.pocketkey.host"
        const val EXTENSION_ID = "bamllhbnhcdlhgjdgkanlljegkolkifm"

        /** Mehrteilige öffentliche Endungen, unter denen nicht auf Subdomains erweitert wird. */
        private val multiSuffix = setOf("co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au", "co.nz", "co.jp", "com.br", "com.cn", "co.za", "com.tr", "co.in", "com.mx", "github.io", "gitlab.io", "netlify.app", "vercel.app", "pages.dev", "herokuapp.com", "blogspot.com", "azurewebsites.net", "cloudfront.net", "web.app", "firebaseapp.com")

        fun parse(s: String): URI? = runCatching {
            val t = s.trim()
            val u = URI(if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(t)) t else "https://$t")
            if (u.scheme?.lowercase() !in setOf("http", "https") || u.host.isNullOrBlank()) null else u
        }.getOrNull()

        private fun host(u: URI) = u.host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        private fun port(u: URI) = if (u.port != -1) u.port else if (u.scheme.equals("http", true)) 80 else 443

        /** Passt die gespeicherte Adresse [stored] zur Seite [page]? */
        fun matches(stored: String, page: URI): Boolean {
            val s = parse(stored) ?: return false
            // kein Herabstufen: für https gespeichert, Seite ist http -> nicht ausfüllen
            if (s.scheme.equals("https", true) && page.scheme.equals("http", true)) return false
            val hasPort = s.port != -1
            if (hasPort && port(s) != port(page)) return false
            val p = host(page)
            val h = host(s).removePrefix("www.")
            if (p == h || p == "www.$h") return true
            // Subdomains nur bei echten Domains (mind. zwei Teile, keine IP, keine öffentliche Endung)
            val isIp = h.all { it.isDigit() || it == '.' } || h.contains(':')
            if (isIp || !h.contains('.') || h in multiSuffix) return false
            return p.endsWith(".$h")
        }

        /** Prüfcode, den App und Addon beide anzeigen: erste 8 Hex-Zeichen von SHA-256(Schlüssel). */
        fun checkCode(keyHex: String): String = hex(sha256(keyHex.encodeToByteArray())).take(8).uppercase().let { it.take(4) + "-" + it.drop(4) }

        fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}
