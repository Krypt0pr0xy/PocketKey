package app.pocketkey.browser

import app.pocketkey.AppState
import app.pocketkey.BrowserBridge
import app.pocketkey.data.Entry
import app.pocketkey.data.JsonCfg
import app.pocketkey.data.Kdf
import app.pocketkey.data.Store
import app.pocketkey.platform.PlatformServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowserBridgeTest {
    private val svc = object : PlatformServices {
        override val platform = "Linux"; override val versionName = "test"
        override fun copy(text: String, sensitive: Boolean) {}
        override fun clearClipboardIf(text: String) {}
        override fun openUrl(url: String) {}
    }

    private fun u(s: String) = BrowserBridge.parse(s)!!

    @Test fun matching() {
        assertTrue(BrowserBridge.matches("https://www.galaxus.ch", u("https://www.galaxus.ch/de/login")))
        assertTrue(BrowserBridge.matches("galaxus.ch", u("https://id.galaxus.ch/")))
        assertTrue(BrowserBridge.matches("https://galaxus.ch", u("https://www.galaxus.ch")))
        assertFalse(BrowserBridge.matches("https://galaxus.ch", u("https://galaxus.ch.evil.com")))
        assertFalse(BrowserBridge.matches("https://galaxus.ch", u("https://evilgalaxus.ch")))
        assertFalse(BrowserBridge.matches("https://galaxus.ch", u("http://galaxus.ch")))            // kein Herabstufen
        assertTrue(BrowserBridge.matches("http://router.local", u("http://router.local/")))
        assertFalse(BrowserBridge.matches("https://example.co.uk", u("https://other.co.uk")))
        assertFalse(BrowserBridge.matches("co.uk", u("https://bank.co.uk")))
        assertFalse(BrowserBridge.matches("https://192.168.1.1", u("https://192.168.1.10")))
        assertTrue(BrowserBridge.matches("https://192.168.1.1:8443", u("https://192.168.1.1:8443/x")))
        assertFalse(BrowserBridge.matches("https://192.168.1.1:8443", u("https://192.168.1.1/")))
        assertFalse(BrowserBridge.matches("https://me.github.io", u("https://evil.github.io")))
        assertNull(BrowserBridge.parse("file:///etc/passwd"))
        assertNull(BrowserBridge.parse("javascript:alert(1)"))
    }

    @Test fun protocol() {
        val dir = kotlin.io.path.createTempDirectory("pkb").toFile()
        val store = Store(File(dir, "v").apply { mkdirs() }.path.toPath())
        val state = AppState(store, CoroutineScope(Dispatchers.Unconfined), svc)
        store.create("pw-pw-pw-pw-12345", Kdf(m = 8 * 1024, t = 1, p = 1))
        store.save(null, Entry(title = "Galaxus", username = "anna", password = "geheim1", urls = listOf("https://www.galaxus.ch"), totp = "JBSWY3DPEHPK3PXP"))
        store.save(null, Entry(title = "Andere", username = "x", password = "geheim2", urls = listOf("https://example.com")))
        var asked: String? = null
        var allow = false
        val bridge = BrowserBridge(state, dir) { asked = it; allow }
        bridge.start()
        try {
            val info = JsonCfg.parseToJsonElement(File(dir, "browser.json").readText()).jsonObject
            val port = info["port"]!!.jsonPrimitive.content.toInt()
            val token = info["token"]!!.jsonPrimitive.content

            // falsches Token: Verbindung wird geschlossen
            Socket(InetAddress.getLoopbackAddress(), port).use { s ->
                val o = DataOutputStream(s.getOutputStream()); val t = "00".repeat(32).encodeToByteArray()
                o.writeInt(t.size); o.write(t); val m = """{"type":"ping"}""".encodeToByteArray(); o.writeInt(m.size); o.write(m); o.flush()
                assertEquals(-1, s.getInputStream().read())
            }

            Socket(InetAddress.getLoopbackAddress(), port).use { s ->
                val o = DataOutputStream(s.getOutputStream()); val i = DataInputStream(s.getInputStream())
                fun send(j: String): JsonObject {
                    val b = j.encodeToByteArray(); o.writeInt(b.size); o.write(b); o.flush()
                    return JsonCfg.parseToJsonElement(ByteArray(i.readInt()).also { i.readFully(it) }.decodeToString()).jsonObject
                }
                val t = token.encodeToByteArray(); o.writeInt(t.size); o.write(t); o.flush()
                val key = "ab".repeat(32)
                val cl = """"client":{"id":"test-client-1","key":"$key"}"""
                assertEquals("ok", send("""{"type":"ping"}""")["status"]!!.jsonPrimitive.content)
                assertEquals("not_associated", send("""{"type":"logins","url":"https://www.galaxus.ch/",$cl}""")["status"]!!.jsonPrimitive.content)
                // abgelehnt
                assertEquals("denied", send("""{"type":"associate",$cl}""")["status"]!!.jsonPrimitive.content)
                assertEquals(BrowserBridge.checkCode(key), asked)
                allow = true
                assertEquals("ok", send("""{"type":"associate",$cl}""")["status"]!!.jsonPrimitive.content)
                assertFalse(File(dir, "browser-clients.json").readText().contains(key))   // nur Hash gespeichert

                val r = send("""{"type":"logins","url":"https://id.galaxus.ch/login",$cl}""")
                val logins = r["logins"]!!.jsonArray
                assertEquals(1, logins.size)
                assertFalse(r.toString().contains("geheim"))      // Liste ohne Passwörter
                val id = logins[0].jsonObject["id"]!!.jsonPrimitive.content
                val f = send("""{"type":"fill","url":"https://id.galaxus.ch/login","id":"$id",$cl}""")
                assertEquals("geheim1", f["password"]!!.jsonPrimitive.content)
                assertEquals(6, f["totp"]!!.jsonPrimitive.content.length)
                // gleicher Eintrag, fremde Seite: verweigert
                assertEquals("no_match", send("""{"type":"fill","url":"https://galaxus.ch.evil.com/","id":"$id",$cl}""")["status"]!!.jsonPrimitive.content)
                // falscher Schlüssel
                assertEquals("not_associated", send("""{"type":"logins","url":"https://www.galaxus.ch/","client":{"id":"test-client-1","key":"${"cd".repeat(32)}"}}""")["status"]!!.jsonPrimitive.content)
                // gesperrt
                store.lock()
                assertEquals("locked", send("""{"type":"fill","url":"https://id.galaxus.ch/login","id":"$id",$cl}""")["status"]!!.jsonPrimitive.content)
            }
        } finally { bridge.stop(); dir.deleteRecursively() }
        assertFalse(File(dir, "browser.json").exists())
    }
}
