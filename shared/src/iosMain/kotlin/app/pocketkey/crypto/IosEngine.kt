package app.pocketkey.crypto

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

@OptIn(ExperimentalForeignApi::class)
private fun osRandom(n: Int): ByteArray {
    val b = ByteArray(n)
    if (n == 0) return b
    val rc = b.usePinned { SecRandomCopyBytes(kSecRandomDefault, n.toULong(), it.addressOf(0)) }
    check(rc == errSecSuccess) { "Zufallsgenerator nicht verfügbar" }
    return b
}

private val ios = PureEngine(::osRandom)

actual val engine: CryptoEngine get() = ios
