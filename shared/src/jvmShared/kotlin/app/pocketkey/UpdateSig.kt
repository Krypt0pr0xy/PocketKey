package app.pocketkey

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.util.Base64

/** Prüft die Ed25519-Signatur von version.json (scripts/publish.sh signiert sie): nur signierte Updates werden installiert. */
object UpdateSig {
    private val PUBLIC_KEY: ByteArray = Base64.getDecoder().decode("0ckUknbiu4SgWJqLv3oPcobeVZyripEZ+c60QkJrElE=")
    const val VERSION_URL = "https://raw.githubusercontent.com/Krypt0pr0xy/PocketKey/apk/version.json"

    fun verify(json: ByteArray, sigB64: String): Boolean = runCatching {
        val sig = Base64.getDecoder().decode(sigB64.trim())
        if (sig.size != 64) return false
        val v = Ed25519Signer(); v.init(false, Ed25519PublicKeyParameters(PUBLIC_KEY, 0)); v.update(json, 0, json.size)
        v.verifySignature(sig)
    }.getOrDefault(false)

    /** Lädt [url] (klein, ohne Cache) als Bytes, nur HTTPS. */
    fun fetch(url: String, max: Int = 1 shl 20): ByteArray {
        require(url.startsWith("https://"))
        val c = java.net.URL("$url?t=${System.currentTimeMillis()}").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000; c.useCaches = false; c.instanceFollowRedirects = false
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { inp ->
                val buf = ByteArray(8192)
                while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) error("zu gross") }
            }
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    /** version.json laden und Signatur (version.sig) prüfen; wirft bei falscher Signatur. */
    fun fetchVerified(versionUrl: String = VERSION_URL): String {
        val json = fetch(versionUrl)
        val sig = String(fetch(versionUrl.removeSuffix(".json") + ".sig", 4096))
        if (!verify(json, sig)) error("Update-Signatur ungültig – Update abgelehnt")
        return String(json)
    }

    /** Lädt [url] nach [out], prüft SHA-256, folgt nur HTTPS-Weiterleitungen. */
    fun download(url: String, sha256: String, out: java.io.File, progress: (Float) -> Unit) {
        var u = java.net.URL(url)
        var c: java.net.HttpURLConnection
        var hops = 0
        while (true) {
            if (u.protocol != "https") error("unsichere Adresse")
            c = u.openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
            val code = c.responseCode
            if (code in 300..399 && hops++ < 5) { val loc = c.getHeaderField("Location") ?: error("Weiterleitung ohne Ziel"); c.disconnect(); u = java.net.URL(u, loc); continue }
            if (code != 200) { c.disconnect(); error("HTTP $code") }
            break
        }
        val total = c.contentLengthLong
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val part = java.io.File(out.parentFile, out.name + ".part")
        try {
            c.inputStream.use { inp -> part.outputStream().use { os ->
                val buf = ByteArray(64 * 1024); var done = 0L
                while (true) { val n = inp.read(buf); if (n < 0) break; os.write(buf, 0, n); md.update(buf, 0, n); done += n; if (total > 0) progress(done.toFloat() / total) }
            } }
        } finally { c.disconnect() }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (!sha.equals(sha256, ignoreCase = true)) { part.delete(); error("Prüfsumme stimmt nicht – Update abgelehnt") }
        out.delete()
        if (!part.renameTo(out)) error("Konnte Update nicht speichern")
    }
}
