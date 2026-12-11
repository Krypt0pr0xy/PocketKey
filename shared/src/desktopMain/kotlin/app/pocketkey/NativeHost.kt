package app.pocketkey

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.system.exitProcess

/**
 * Native-Messaging-Host: vom Browser gestartet (nur für die PocketKey-Addon-ID), reicht Nachrichten
 * zwischen Addon (stdin/stdout, 4-Byte-Länge little-endian) und laufender PocketKey-App (127.0.0.1) durch.
 * Hält selbst keine Daten.
 */
object NativeHost {
    @JvmStatic
    fun main(args: Array<String>) {
        // Chrome/Brave übergeben die aufrufende Herkunft als erstes Argument
        if (args.none { it.trimEnd('/') == "chrome-extension://${BrowserBridge.EXTENSION_ID}" }) exitProcess(1)
        val stdin = System.`in`
        val stdout = BufferedOutputStream(FileOutputStream(FileDescriptor.out))
        System.setOut(java.io.PrintStream(java.io.OutputStream.nullOutputStream()))
        var conn: Pair<DataInputStream, DataOutputStream>? = null
        while (true) {
            val msg = readNative(stdin) ?: break
            if (conn == null) conn = connect()
            val reply = conn?.let { (i, o) ->
                runCatching {
                    o.writeInt(msg.size); o.write(msg); o.flush()
                    val n = i.readInt()
                    require(n in 0..BrowserBridge.MAX_FRAME)
                    ByteArray(n).also { i.readFully(it) }
                }.getOrNull()
            }
            if (reply == null) conn = null
            writeNative(stdout, reply ?: """{"status":"no_app","message":"PocketKey läuft nicht"}""".encodeToByteArray())
        }
        exitProcess(0)
    }

    private fun connect(): Pair<DataInputStream, DataOutputStream>? = runCatching {
        val info = app.pocketkey.data.JsonCfg.parseToJsonElement(File(DesktopInfo.dataDir, "browser.json").readText()) as kotlinx.serialization.json.JsonObject
        val port = info["port"].toString().toInt()
        val token = (info["token"] as kotlinx.serialization.json.JsonPrimitive).content
        val s = Socket()
        s.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2000)
        s.soTimeout = 120_000
        val o = DataOutputStream(s.getOutputStream().buffered())
        val t = token.encodeToByteArray()
        o.writeInt(t.size); o.write(t); o.flush()
        DataInputStream(s.getInputStream().buffered()) to o
    }.getOrNull()

    private fun readNative(inp: InputStream): ByteArray? {
        val h = inp.readNBytes(4)
        if (h.size < 4) return null
        val n = (h[0].toInt() and 0xff) or ((h[1].toInt() and 0xff) shl 8) or ((h[2].toInt() and 0xff) shl 16) or ((h[3].toInt() and 0xff) shl 24)
        if (n !in 0..BrowserBridge.MAX_FRAME) return null
        val b = inp.readNBytes(n)
        return if (b.size == n) b else null
    }

    private fun writeNative(out: java.io.OutputStream, b: ByteArray) {
        val n = b.size
        out.write(byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()))
        out.write(b); out.flush()
    }
}

/** Registriert den Host bei Brave, Chrome, Edge und Chromium (pro Benutzer, ohne Admin-Rechte). */
object NativeHostInstall {
    private val home = File(System.getProperty("user.home"))
    private val browserDir get() = File(DesktopInfo.dataDir, "browser")
    private val manifestName = "${BrowserBridge.HOST_NAME}.json"

    private val linuxDirs = listOf(".config/BraveSoftware/Brave-Browser", ".config/google-chrome", ".config/chromium", ".config/microsoft-edge")
    private val macDirs = listOf("Library/Application Support/BraveSoftware/Brave-Browser", "Library/Application Support/Google/Chrome", "Library/Application Support/Chromium", "Library/Application Support/Microsoft Edge")
    private val winKeys = listOf("Software\\Google\\Chrome", "Software\\BraveSoftware\\Brave-Browser", "Software\\Microsoft\\Edge", "Software\\Chromium")
        .map { "HKCU\\$it\\NativeMessagingHosts\\${BrowserBridge.HOST_NAME}" }

    /** Einrichten; liefert eine Fehlermeldung oder null. */
    fun install(): String? = runCatching {
        val jar = DesktopInfo.jar ?: return "Nur in der installierten App möglich"
        val win = DesktopInfo.os == "windows"
        val java = File(System.getProperty("java.home"), "bin/" + if (win) "java.exe" else "java")
        browserDir.mkdirs()
        val data = DesktopInfo.dataDir.absolutePath
        val script = File(browserDir, if (win) "pocketkey-host.bat" else "pocketkey-host.sh")
        if (win) script.writeText("@echo off\r\n\"${java.absolutePath}\" -Xshare:auto -XX:TieredStopAtLevel=1 \"-Dpocketkey.data=$data\" -cp \"${jar.absolutePath}\" app.pocketkey.NativeHost %*\r\n")
        else {
            fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
            script.writeText("#!/bin/sh\nexec ${q(java.absolutePath)} -Xshare:auto -XX:TieredStopAtLevel=1 ${q("-Dpocketkey.data=$data")} -cp ${q(jar.absolutePath)} app.pocketkey.NativeHost \"$@\"\n")
            script.setExecutable(true, true)
        }
        val manifest = """{
  "name": "${BrowserBridge.HOST_NAME}",
  "description": "PocketKey",
  "path": ${kotlinx.serialization.json.JsonPrimitive(script.absolutePath)},
  "type": "stdio",
  "allowed_origins": ["chrome-extension://${BrowserBridge.EXTENSION_ID}/"]
}
"""
        when (DesktopInfo.os) {
            "windows" -> {
                val m = File(browserDir, manifestName).apply { writeText(manifest) }
                for (k in winKeys) ProcessBuilder("reg", "add", k, "/ve", "/t", "REG_SZ", "/d", m.absolutePath, "/f").redirectErrorStream(true).start().apply { inputStream.readAllBytes(); waitFor() }
            }
            else -> {
                val dirs = if (DesktopInfo.os == "mac") macDirs else linuxDirs
                val present = dirs.filter { File(home, it).isDirectory }.ifEmpty { listOf(dirs.first()) }
                for (d in present) File(home, "$d/NativeMessagingHosts").apply { mkdirs() }.resolve(manifestName).writeText(manifest)
            }
        }
        null
    }.getOrElse { it.message ?: "Fehler" }

    fun uninstall() {
        runCatching {
            if (DesktopInfo.os == "windows") for (k in winKeys) ProcessBuilder("reg", "delete", k, "/f").redirectErrorStream(true).start().apply { inputStream.readAllBytes(); waitFor() }
            else for (d in linuxDirs + macDirs) File(home, "$d/NativeMessagingHosts/$manifestName").delete()
            browserDir.deleteRecursively()
        }
    }
}
