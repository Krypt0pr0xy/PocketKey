package app.pocketkey.platform

import java.util.concurrent.locks.ReentrantLock

actual fun nowMillis(): Long = System.currentTimeMillis()

actual class Lock actual constructor() {
    private val l = ReentrantLock()
    actual fun lock() = l.lock()
    actual fun unlock() = l.unlock()
}

actual fun defaultDeviceName(): String = System.getProperty("pocketkey.deviceName")
    ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" }
    ?: System.getProperty("os.name") ?: "Gerät"

actual fun startThread(name: String, block: () -> Unit) {
    Thread({ runCatching(block) }, name).apply { isDaemon = true }.start()
}

actual fun protectFile(path: String) {
    runCatching {
        val p = java.nio.file.Paths.get(path)
        if (java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
            java.nio.file.Files.setPosixFilePermissions(p, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        else java.io.File(path).run { setReadable(false, false); setReadable(true, true); setWritable(false, false); setWritable(true, true) }
    }
}

actual fun tzOffsetMinutes(ms: Long): Int = java.util.TimeZone.getDefault().getOffset(ms) / 60_000
