@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.pocketkey

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.ComposeUIViewController
import app.pocketkey.data.Store
import app.pocketkey.data.ThemeMode
import app.pocketkey.platform.LocalServices
import app.pocketkey.ui.AppTheme
import kotlinx.coroutines.MainScope
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileProtectionComplete
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIViewController

private fun vaultDir(): String {
    val fm = NSFileManager.defaultManager
    val base = fm.URLsForDirectory(NSApplicationSupportDirectory, NSUserDomainMask).first() as NSURL
    val dir = base.URLByAppendingPathComponent("PocketKey")!!
    fm.createDirectoryAtURL(dir, true, mapOf<Any?, Any?>(NSFileProtectionKey to NSFileProtectionComplete), null)
    // nicht ins iCloud-/iTunes-Backup
    dir.setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
    return dir.path!!
}

private val services = IosServices()
private val state: AppState by lazy {
    AppState(Store(vaultDir().toPath()), MainScope(), services).also { a ->
        val nc = NSNotificationCenter.defaultCenter
        nc.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ -> a.onBackground(); a.stop() }
        nc.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> a.start() }
        a.start()
    }
}

/** Einstieg für die Swift-App (iosApp/PocketKey/App.swift). */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController {
    val a = state
    val vc = ComposeUIViewController {
        val dark = when (a.settings.theme) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
        CompositionLocalProvider(LocalServices provides services) {
            AppTheme(dark = dark, style = a.settings.style) { App(a) }
        }
    }
    services.controller = vc
    return vc
}

/** Für den Swift-Datenschutzschirm: true, wenn der Tresor gerade gesperrt ist. */
@Suppress("unused") fun isLocked(): Boolean = !state.unlocked
