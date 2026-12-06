package app.pocketkey.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.pocketkey.App
import app.pocketkey.AppState
import app.pocketkey.Filter
import app.pocketkey.Tab
import app.pocketkey.data.Entry
import app.pocketkey.data.EntryType
import app.pocketkey.data.Field
import app.pocketkey.data.Kdf
import app.pocketkey.data.Store
import app.pocketkey.data.ThemeStyle
import app.pocketkey.platform.LocalServices
import app.pocketkey.platform.PlatformServices
import app.pocketkey.ui.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** Rendert die Oberfläche ohne Bildschirm als PNG (build/screens). */
class ScreensTest {
    private val out = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }

    private object Svc : PlatformServices {
        override val platform = "Linux"; override val versionName = "0.1.0"
        override fun copy(text: String, sensitive: Boolean) {}
        override fun clearClipboardIf(text: String) {}
        override fun openUrl(url: String) {}
        override fun qrMatrix(text: String) = app.pocketkey.qrMatrixJvm(text)
    }

    private fun shot(name: String, w: Int, h: Int, dark: Boolean, style: ThemeStyle, a: AppState) {
        val phone = name.startsWith("phone")
        ImageComposeScene(w, h, Density(if (phone) 2.5f else 1.25f)) {
            CompositionLocalProvider(LocalServices provides Svc) { AppTheme(dark, style) { App(a) } }
        }.use { s ->
            s.render(0); s.render(500_000_000)
            val img = s.render(1_000_000_000)
            File(out, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    private fun state(): AppState {
        val st = Store(Files.createTempDirectory("pkshot").toFile().toOkioPath())
        val a = AppState(st, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), Svc)
        runBlocking { a.create("korrekt-pferd-batterie-heftklammer", Kdf(m = 64 * 1024, t = 2, p = 1)) }
        st.save(null, Entry(title = "Digitec Galaxus", username = "anna.muster@example.ch", password = "Vq7#kP2!mZx9@Lr4", urls = listOf("https://www.galaxus.ch"), folder = "Shopping", favorite = true))
        val bank = st.save(null, Entry(title = "PostFinance", username = "anna.muster", password = "Fenster-Wolke-Tiger-Bratpfanne-42", urls = listOf("https://www.postfinance.ch"), totp = "JBSWY3DPEHPK3PXP", folder = "Finanzen", notes = "Vertragsnummer im Ordner Bank.\nKarte gesperrt? 0848 888 700", tags = listOf("bank", "wichtig")))
        st.save(null, Entry(title = "GitHub", username = "amuster", password = "hunter2", urls = listOf("https://github.com"), totp = "JBSWY3DPEHPK3PXP", folder = "Arbeit"))
        st.save(null, Entry(title = "Gmail", username = "anna@gmail.com", password = "hunter2", urls = listOf("https://mail.google.com")))
        st.save(null, Entry(type = EntryType.CARD, title = "Visa Kreditkarte", fields = listOf(Field("Karteninhaber", "Anna Muster"), Field("Kartennummer", "4111 1111 1111 1111", true), Field("Gültig bis", "08/29"))))
        st.save(null, Entry(type = EntryType.WIFI, title = "WLAN Zuhause", username = "Muster-5G", password = "Lampe-Ofen-Regen-77"))
        st.save(null, Entry(type = EntryType.NOTE, title = "Notfallplan", notes = "Wiederherstellungsschlüssel liegt im Bankschliessfach."))
        st.save(null, Entry(title = "SBB", username = "anna.muster@example.ch", password = "z8\$Rt!q2Wn#4Pc6b", urls = listOf("https://www.sbb.ch"), favorite = true))
        a.selected = bank
        return a
    }

    @Test fun icon() {
        ImageComposeScene(512, 512, Density(1f)) {
            androidx.compose.foundation.Image(AppIcon, null, Modifier.fillMaxSize())
        }.use { s -> File(out, "icon.png").writeBytes(s.render().encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    @Test fun screens() {
        val a = state()
        for (style in ThemeStyle.entries) {
            val n = style.name.lowercase()
            a.tab = Tab.VAULT
            shot("pc-$n", 1280, 800, style == ThemeStyle.TERMINAL || style == ThemeStyle.FEUILLETON, style, a)
            val sel = a.selected
            a.selected = null
            shot("phone-list-$n", 1080, 2280, style == ThemeStyle.TERMINAL, style, a)
            a.selected = sel
            shot("phone-detail-$n", 1080, 2280, style == ThemeStyle.TERMINAL, style, a)
        }
        a.tab = Tab.GENERATOR; shot("phone-generator", 1080, 2280, false, ThemeStyle.KONTRAST, a)
        a.tab = Tab.SYNC; a.sync.startPairing(); shot("pc-sync", 1280, 800, true, ThemeStyle.KONTRAST, a); a.sync.stopPairing()
        a.tab = Tab.SETTINGS; shot("pc-settings", 1280, 800, false, ThemeStyle.MAGAZIN, a)
        a.tab = Tab.VAULT; a.editing = a.selected; shot("phone-edit", 1080, 2280, false, ThemeStyle.KONTRAST, a); a.editing = null
        a.filter = Filter.REUSED; a.selected = null; shot("phone-reused", 1080, 2280, true, ThemeStyle.MAGAZIN, a); a.filter = Filter.ALL
        a.lock()
        shot("phone-lock", 1080, 2280, true, ThemeStyle.KONTRAST, a)
        shot("pc-lock", 1280, 800, false, ThemeStyle.FEUILLETON, a)
        val fresh = AppState(Store(Files.createTempDirectory("pkshot2").toFile().toOkioPath()), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), Svc)
        shot("phone-setup", 1080, 2280, false, ThemeStyle.KONTRAST, fresh)
    }
}
