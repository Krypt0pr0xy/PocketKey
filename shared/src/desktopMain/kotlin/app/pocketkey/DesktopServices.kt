package app.pocketkey

import app.pocketkey.platform.PlatformServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.awt.datatransfer.Transferable
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI

/**
 * PC: Zwischenablage, Browser, Dateidialoge, QR-Code.
 * Kopierte Passwörter werden als vertraulich markiert: Windows nimmt sie nicht in den Zwischenablage-Verlauf
 * und die Cloud-Zwischenablage auf, KDE/Klipper speichert sie nicht.
 */
class DesktopServices(private val frame: () -> Frame?) : PlatformServices {
    override val platform = DesktopInfo.platform
    override val versionName = DesktopInfo.versionName

    /** Wird von Main gesetzt, sobald der App-Zustand existiert. */
    var bridge: BrowserBridge? = null
    override val canBrowserAddon get() = bridge != null
    override fun setBrowserAddon(on: Boolean): String? {
        val b = bridge ?: return "Nicht verfügbar"
        return if (on) NativeHostInstall.install() ?: runCatching { b.start(); null }.getOrElse { it.message ?: "Fehler" }
        else { b.stop(); NativeHostInstall.uninstall(); null }
    }
    override fun browserClientCount() = bridge?.clients()?.size ?: 0
    override fun removeBrowserClients() { bridge?.removeAllClients() }

    /** Rückfrage, wenn sich ein Browser-Addon verbinden will. */
    fun confirmBrowser(code: String): Boolean {
        var ok = false
        javax.swing.SwingUtilities.invokeAndWait {
            val f = frame()
            runCatching { f?.isVisible = true; f?.toFront(); f?.requestFocus() }
            ok = javax.swing.JOptionPane.showConfirmDialog(
                f,
                "Ein Browser-Addon möchte sich mit PocketKey verbinden.\n\nPrüfcode: $code\n\nZeigt das Addon genau diesen Code an?\nNur dann auf „Ja“ klicken.",
                "PocketKey – Browser-Addon verbinden",
                javax.swing.JOptionPane.YES_NO_OPTION,
                javax.swing.JOptionPane.WARNING_MESSAGE,
            ) == javax.swing.JOptionPane.YES_OPTION
        }
        return ok
    }

    private val hints: List<Pair<DataFlavor, ByteArray>> = runCatching {
        val map = SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap
        fun flavor(native: String, data: ByteArray): Pair<DataFlavor, ByteArray> {
            val f = DataFlavor("application/x-pocketkey-${native.lowercase()};class=java.io.InputStream", native)
            map.addUnencodedNativeForFlavor(f, native); map.addFlavorForUnencodedNative(native, f)
            return f to data
        }
        if (DesktopInfo.os == "windows") listOf(
            flavor("ExcludeClipboardContentFromMonitorProcessing", ByteArray(4)),
            flavor("CanIncludeInClipboardHistory", ByteArray(4)),
            flavor("CanUploadToCloudClipboard", ByteArray(4)),
        ) else listOf(flavor("x-kde-passwordManagerHint", "secret".toByteArray()))
    }.getOrDefault(emptyList())

    private class SecretSelection(private val text: String, private val extra: List<Pair<DataFlavor, ByteArray>>) : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> = (listOf(DataFlavor.stringFlavor) + extra.map { it.first }).toTypedArray()
        override fun isDataFlavorSupported(f: DataFlavor) = getTransferDataFlavors().any { it == f }
        override fun getTransferData(f: DataFlavor): Any {
            if (f == DataFlavor.stringFlavor) return text
            val e = extra.firstOrNull { it.first == f } ?: throw java.awt.datatransfer.UnsupportedFlavorException(f)
            return ByteArrayInputStream(e.second)
        }
    }

    override fun copy(text: String, sensitive: Boolean) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(SecretSelection(text, if (sensitive) hints else emptyList()), null) }
            .onFailure { runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null) } }
    }

    override fun clearClipboardIf(text: String) {
        runCatching {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            val cur = cb.getData(DataFlavor.stringFlavor) as? String
            if (cur == text) cb.setContents(java.awt.datatransfer.StringSelection(""), null)
        }
    }

    override fun openUrl(url: String) {
        val u = runCatching { URI(url) }.getOrNull() ?: return
        if (u.scheme?.lowercase() !in setOf("http", "https")) return   // keine file:, javascript: usw.
        runCatching { Desktop.getDesktop().browse(u) }.onFailure { if (DesktopInfo.os == "linux") runCatching { ProcessBuilder("xdg-open", u.toString()).start() } }
    }

    override suspend fun openTextFile(): String? = withContext(Dispatchers.Main) {
        val d = FileDialog(frame(), "Datei importieren", FileDialog.LOAD)
        d.isVisible = true
        val f = d.file?.let { File(d.directory, it) } ?: return@withContext null
        withContext(Dispatchers.IO) { if (f.length() > 50L * 1024 * 1024) null else f.readText() }
    }

    override suspend fun saveFile(suggestedName: String, bytes: ByteArray): Boolean = withContext(Dispatchers.Main) {
        val d = FileDialog(frame(), "Speichern", FileDialog.SAVE)
        d.file = suggestedName
        d.isVisible = true
        val f = d.file?.let { File(d.directory, it) } ?: return@withContext false
        withContext(Dispatchers.IO) { f.writeBytes(bytes); app.pocketkey.platform.protectFile(f.absolutePath) }
        true
    }

    override fun qrMatrix(text: String) = qrMatrixJvm(text)
}
