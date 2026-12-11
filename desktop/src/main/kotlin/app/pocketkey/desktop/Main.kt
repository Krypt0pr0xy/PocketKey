package app.pocketkey.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.pocketkey.App
import app.pocketkey.AppState
import app.pocketkey.BackHolder
import app.pocketkey.BrowserBridge
import app.pocketkey.NativeHostInstall
import app.pocketkey.DesktopInfo
import app.pocketkey.DesktopServices
import app.pocketkey.LocalBack
import app.pocketkey.UpdateCheck
import app.pocketkey.data.Store
import app.pocketkey.data.ThemeMode
import app.pocketkey.platform.LocalServices
import app.pocketkey.ui.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.Path.Companion.toOkioPath
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import javax.swing.JOptionPane
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // Neuere Version über das Update geladen? Dann diese starten (nur signierte, geprüfte JAR liegt dort).
    val self = DesktopInfo.jar
    val upd = DesktopInfo.updateJar
    if (self != null && self.canonicalPath != upd.canonicalPath && upd.exists()) {
        val v = DesktopInfo.readJarVersion(upd)
        if (v != null && (v.first > DesktopInfo.versionCode || (v.first == DesktopInfo.versionCode && v.second > DesktopInfo.buildId))) {
            runCatching { DesktopInfo.launch(upd, args); exitProcess(0) }
        }
    }
    // Nur eine Instanz pro Datenordner
    val lock = runCatching { FileChannel.open(File(DesktopInfo.dataDir, ".lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock() }.getOrNull()
    if (lock == null) {
        runCatching { JOptionPane.showMessageDialog(null, "PocketKey läuft bereits.", "PocketKey", JOptionPane.INFORMATION_MESSAGE) }
        exitProcess(0)
    }
    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    var frame: java.awt.Frame? = null
    val services = DesktopServices { frame }
    val store = Store(DesktopInfo.dataDir.toOkioPath())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val state = AppState(store, scope, services)
    state.start()
    val bridge = BrowserBridge(state) { services.confirmBrowser(it) }
    services.bridge = bridge
    if (state.settings.browserAddon) { NativeHostInstall.install(); runCatching { bridge.start() } }

    application {
        val back = remember { BackHolder() }
        val ws = rememberWindowState(width = 1280.dp, height = 820.dp)
        Window(
            onCloseRequest = { bridge.stop(); state.lock(); state.stop(); exitApplication() },
            title = "PocketKey",
            icon = AppIcon,
            state = ws,
            onPreviewKeyEvent = { e ->
                when {
                    e.type != KeyEventType.KeyDown -> false
                    e.key == Key.Escape -> { back.value?.invoke(); back.value != null }
                    e.isCtrlPressed && e.key == Key.L -> { state.lock(); true }          // Strg+L: sperren
                    e.isCtrlPressed && e.key == Key.F -> { state.tab = app.pocketkey.Tab.VAULT; false }
                    else -> false
                }
            },
        ) {
            frame = window
            // Minimieren = sperren (falls eingestellt)
            LaunchedEffect(ws.isMinimized) { if (ws.isMinimized) state.onBackground() }
            val dark = when (state.settings.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            CompositionLocalProvider(LocalBack provides back, LocalServices provides services) {
                AppTheme(dark = dark, style = state.settings.style) {
                    App(state)
                    if (state.settings.autoUpdate) UpdateCheck(auto = true)
                }
            }
            @Suppress("UNUSED_EXPRESSION") WindowPlacement.Floating
        }
    }
}
