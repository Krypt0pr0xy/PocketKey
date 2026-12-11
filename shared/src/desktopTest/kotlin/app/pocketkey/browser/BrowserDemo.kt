package app.pocketkey.browser

import app.pocketkey.AppState
import app.pocketkey.BrowserBridge
import app.pocketkey.data.Entry
import app.pocketkey.data.Kdf
import app.pocketkey.data.Store
import app.pocketkey.platform.PlatformServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okio.Path.Companion.toPath
import java.io.File
import kotlin.test.Test

/** Hilfe für den Browser-Test (scripts/browser-e2e.js): App mit Brücke, PK_BROWSER_DIR, PK_SITE (Adresse der Testseite). */
class BrowserDemo {
    @Test fun run() {
        val dir = System.getenv("PK_BROWSER_DIR")?.let { File(it) } ?: return
        val site = System.getenv("PK_SITE") ?: return
        val svc = object : PlatformServices {
            override val platform = "Linux"; override val versionName = "test"
            override fun copy(text: String, sensitive: Boolean) {}
            override fun clearClipboardIf(text: String) {}
            override fun openUrl(url: String) {}
        }
        val store = Store(File(dir, "vault").apply { mkdirs() }.path.toPath())
        val state = AppState(store, CoroutineScope(Dispatchers.Unconfined), svc)
        store.create("pw-pw-pw-pw-12345", Kdf(m = 8 * 1024, t = 1, p = 1))
        store.save(null, Entry(title = "Testseite", username = "anna@example.ch", password = "S3hr-geheim!", urls = listOf(site), totp = "JBSWY3DPEHPK3PXP"))
        store.save(null, Entry(title = "Fremd", username = "x", password = "nein", urls = listOf("https://example.com")))
        val bridge = BrowserBridge(state, dir) { code -> File(dir, "asked.txt").writeText(code); true }
        bridge.start()
        File(dir, "ready").writeText("1")
        val stop = File(dir, "stop")
        while (!stop.exists()) Thread.sleep(200)
        bridge.stop()
    }
}
