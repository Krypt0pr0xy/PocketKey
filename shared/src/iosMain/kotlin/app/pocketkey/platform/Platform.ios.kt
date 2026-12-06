@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.pocketkey.platform

import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970

import platform.Foundation.NSDate
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSThread
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDevice

actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual class Lock actual constructor() {
    private val l = NSRecursiveLock()
    actual fun lock() = l.lock()
    actual fun unlock() = l.unlock()
}

actual fun defaultDeviceName(): String = UIDevice.currentDevice.name.ifBlank { "iPhone" }

actual fun startThread(name: String, block: () -> Unit) {
    val t = NSThread { runCatching(block) }
    t.name = name
    t.start()
}

actual fun protectFile(path: String) {
    runCatching {
        platform.Foundation.NSFileManager.defaultManager.setAttributes(
            mapOf<Any?, Any?>(platform.Foundation.NSFileProtectionKey to platform.Foundation.NSFileProtectionComplete), path, null,
        )
    }
}

actual fun tzOffsetMinutes(ms: Long): Int =
    (NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(ms / 1000.0)) / 60).toInt()
