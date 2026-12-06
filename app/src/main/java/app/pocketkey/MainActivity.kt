package app.pocketkey

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.pocketkey.data.Store
import app.pocketkey.data.ThemeMode
import app.pocketkey.platform.LocalServices
import app.pocketkey.ui.AppTheme
import okio.Path.Companion.toOkioPath
import java.io.File

/** Hält Tresor-Zustand und Sync über Drehungen hinweg (nur im Arbeitsspeicher, solange die App läuft). */
class MainViewModel(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    private val wifi = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val mlock = wifi.createMulticastLock("pocketkey-sync").apply { setReferenceCounted(false) }
    val services = AndroidServices(app.applicationContext)
    val state = run {
        System.setProperty("pocketkey.deviceName", android.os.Build.MODEL)
        // noBackupFilesDir: nie in Cloud-Backups oder Gerätetransfer
        val dir = File(app.noBackupFilesDir, "vault").apply { mkdirs() }
        AppState(
            Store(dir.toOkioPath()), viewModelScope, services,
            onNetStart = { runCatching { mlock.acquire() } },
            onNetStop = { runCatching { if (mlock.isHeld) mlock.release() } },
        )
    }

    override fun onCleared() { state.lock(); state.stop() }
}

class MainActivity : FragmentActivity() {
    private fun vm() = ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[MainViewModel::class.java]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val m = vm()
        m.services.attach(this)   // setzt FLAG_SECURE vor dem ersten Bild
        enableEdgeToEdge()
        val a = m.state
        setContent {
            val dark = when (a.settings.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            CompositionLocalProvider(LocalServices provides m.services) {
                AppTheme(dark = dark, style = a.settings.style) {
                    App(a)
                    if (a.settings.autoUpdate) UpdateCheck(auto = true)
                }
            }
        }
    }

    override fun onDestroy() { vm().services.detach(this); super.onDestroy() }

    // Sync nur, solange die App sichtbar ist; im Hintergrund sperren (Einstellung)
    override fun onStart() { super.onStart(); vm().state.start() }
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) { vm().state.onBackground(); vm().state.stop() }
    }
}
