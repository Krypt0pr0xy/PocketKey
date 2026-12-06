package app.pocketkey.sync

import app.pocketkey.crypto.Crypto
import app.pocketkey.data.Entry
import app.pocketkey.data.Kdf
import app.pocketkey.data.Store
import app.pocketkey.platform.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Kopplung + Sync über echte Sockets (Loopback) mit der Plattform-Engine:
 * JVM = java.net + BouncyCastle, iOS-Simulator = POSIX-Sockets + reine Kotlin-Krypto.
 */
class SyncLoopbackTest {
    private val kdf = Kdf(m = 64 * 1024, t = 2, p = 1)
    private fun store(): Store {
        val d = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / ("pkt-" + Crypto.random(8).toHexString())
        FileSystem.SYSTEM.createDirectories(d)
        return Store(d)
    }

    private suspend fun waitFor(ms: Long = 20_000, cond: () -> Boolean) {
        val end = nowMillis() + ms
        while (nowMillis() < end) { if (cond()) return; delay(100) }
        error("Zeitüberschreitung")
    }

    @Test fun pairAndSyncOverLoopback() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val a = store(); a.create("master-passwort-1", kdf)
        val id = a.save(null, Entry(title = "Bank", password = "geheim-1", totp = "JBSWY3DPEHPK3PXP"))
        val sa = SyncService(a, scope, "Test"); sa.start()
        val port = sa.status.value.tcpPort
        assertTrue(port > 0)
        val code = sa.startPairing()

        val b = store()
        val sb = SyncService(b, scope, "Test")
        assertFailsWith<Exception> { sb.join(listOf("127.0.0.1"), port, Pairing.newCode()) }
        val r = sb.join(listOf("127.0.0.1"), port, code)
        assertEquals(a.vaultId, r.slots.vaultId)
        b.unlock("master-passwort-1")
        sb.start(); sb.syncNow()
        waitFor { b.entry(id)?.password == "geheim-1" }

        val id2 = b.save(null, Entry(title = "Mail", password = "x"))
        sb.localChanged()
        waitFor { a.entry(id2)?.title == "Mail" }

        // Rotation sperrt B aus: A und B gleichen danach nicht mehr ab
        a.rotateVaultKey("master-passwort-1")
        val id3 = a.save(null, Entry(title = "Neu nach Rotation"))
        sb.syncNow(); delay(1500)
        assertEquals(null, b.entry(id3))
        sa.stop(); sb.stop()
    }
}
