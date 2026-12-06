package app.pocketkey.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.pocketkey.App
import app.pocketkey.AppState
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

/** Handy-Bildschirme für die GitHub-Seite (393×851 dp, xxhdpi wie bei den anderen Pocket-Apps). Nur mit PK_DOCS=1. */
class DocsShots {
    private val out = File("build/docs-shots").apply { mkdirs() }

    private object Svc : PlatformServices {
        override val platform = "Android"; override val versionName = "0.1.0"
        override fun copy(text: String, sensitive: Boolean) {}
        override fun clearClipboardIf(text: String) {}
        override fun openUrl(url: String) {}
        override fun qrMatrix(text: String) = app.pocketkey.qrMatrixJvm(text)
        override val canBiometric = true
    }

    private fun shot(name: String, a: AppState, dark: Boolean = false, style: ThemeStyle = ThemeStyle.KONTRAST) {
        ImageComposeScene(1179, 2553, Density(3f)) {
            CompositionLocalProvider(LocalServices provides Svc) { AppTheme(dark, style) { App(a) } }
        }.use { s ->
            s.render(0); s.render(400_000_000); s.render(800_000_000)
            File(out, "$name.png").writeBytes(s.render(1_200_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    @Test fun docs() {
        if (System.getenv("PK_DOCS") == null) return
        val st = Store(Files.createTempDirectory("pkdocs").toFile().toOkioPath())
        val a = AppState(st, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), Svc)
        runBlocking { a.create("korrekt-pferd-batterie-heftklammer", Kdf(m = 64 * 1024, t = 2, p = 1)) }
        a.renameDevice("Pixel 9")
        st.save(null, Entry(title = "Digitec Galaxus", username = "anna.muster@example.ch", password = "Vq7#kP2!mZx9@Lr4", urls = listOf("https://www.galaxus.ch"), folder = "Shopping", favorite = true))
        val bank = st.save(null, Entry(title = "PostFinance", username = "anna.muster", password = "Fenster-Wolke-Tiger-Bratpfanne-42", urls = listOf("https://www.postfinance.ch"), totp = "JBSWY3DPEHPK3PXP", folder = "Finanzen", notes = "Vertragsnummer im Ordner Bank.\nKarte gesperrt? 0848 888 700", tags = listOf("bank", "wichtig")))
        st.save(null, Entry(title = "GitHub", username = "amuster", password = "hunter2", urls = listOf("https://github.com"), totp = "JBSWY3DPEHPK3PXP", folder = "Arbeit"))
        st.save(null, Entry(title = "Gmail", username = "anna@gmail.com", password = "hunter2", urls = listOf("https://mail.google.com")))
        st.save(null, Entry(type = EntryType.CARD, title = "Visa Kreditkarte", fields = listOf(Field("Karteninhaber", "Anna Muster"), Field("Kartennummer", "4111 1111 1111 1111", true), Field("Gültig bis", "08/29"))))
        st.save(null, Entry(type = EntryType.WIFI, title = "WLAN Zuhause", username = "Muster-5G", password = "Lampe-Ofen-Regen-77"))
        st.save(null, Entry(type = EntryType.NOTE, title = "Notfallplan", notes = "Wiederherstellungsschlüssel liegt im Bankschliessfach."))
        st.save(null, Entry(title = "SBB", username = "anna.muster@example.ch", password = "z8\$Rt!q2Wn#4Pc6b", urls = listOf("https://www.sbb.ch"), favorite = true))
        st.save(null, Entry(title = "Swisscom", username = "anna.muster", password = "Kerze-Nebel-Fluss-Sommer-19", urls = listOf("https://www.swisscom.ch")))

        a.tab = Tab.VAULT; a.selected = null; shot("1-list", a)
        a.selected = bank; shot("2-detail", a)
        a.selected = null; a.tab = Tab.GENERATOR; shot("3-generator", a)
        System.setProperty("pocketkey.docsAddress", "192.168.1.23")
        a.sync.start(); val t0 = System.currentTimeMillis(); while (!a.sync.status.value.running && System.currentTimeMillis() - t0 < 10_000) Thread.sleep(50)
        a.tab = Tab.SYNC; a.sync.startPairing(); shot("4-sync", a); a.sync.stopPairing(); a.sync.stop()
        a.tab = Tab.SETTINGS; shot("5-settings", a)
        a.tab = Tab.VAULT; a.selected = bank
        for (style in ThemeStyle.entries) for (dark in listOf(false, true))
            shot("theme-${style.ordinal}-${if (dark) "dark" else "light"}", a, dark, style)
        a.lock(); shot("6-lock", a)
    }
}
