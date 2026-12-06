package app.pocketkey.sync

import app.pocketkey.data.Entry
import app.pocketkey.data.Kdf
import app.pocketkey.data.Store
import app.pocketkey.net.Framed
import app.pocketkey.net.Net
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SyncTest {
    private val kdf = Kdf(m = 64 * 1024, t = 2, p = 1)
    private fun store() = Store(kotlin.io.path.createTempDirectory("pks").toString().toPath())

    private fun waitFor(ms: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(100) }
        error("Zeitüberschreitung")
    }

    @Test fun pairAndSyncOverLoopback() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val a = store(); a.create("master-passwort-1", kdf)
        val id = a.save(null, Entry(title = "Bank", password = "geheim-1"))
        val sa = SyncService(a, scope, "Test"); sa.start()
        val port = sa.status.value.tcpPort
        assertTrue(port > 0)
        val code = sa.startPairing()

        val b = store()
        val sb = SyncService(b, scope, "Test")
        // falscher Code scheitert, verbraucht einen Versuch
        assertFailsWith<Exception> { sb.join(listOf("127.0.0.1"), port, app.pocketkey.sync.Pairing.newCode()) }
        val r = sb.join(listOf("127.0.0.1"), port, code.lowercase())
        assertEquals(a.vaultId, r.slots.vaultId)
        assertTrue(b.isPendingJoin)
        b.unlock("master-passwort-1")
        sb.start()
        sb.syncNow()
        waitFor { b.entry(id)?.password == "geheim-1" }

        // Änderung auf B -> A (A kennt B noch ohne Adresse; B pollt A)
        val id2 = b.save(null, Entry(title = "Mail", password = "x"))
        sb.localChanged()
        waitFor { a.entry(id2) != null }
        // Loopback-Adressen werden nicht als Geräteadresse gemerkt (könnten auf das eigene Gerät zeigen)
        assertTrue(a.peers[b.device.id]?.address?.startsWith("127.") != true)
        // Code ist verbraucht
        assertFailsWith<Exception> { SyncService(store(), scope, "T").join(listOf("127.0.0.1"), port, code) }
        sa.stop(); sb.stop()
    }

    @Test fun foreignVaultIsRejected() {
        val a = store(); a.create("eins-eins-eins", kdf)
        val c = store(); c.create("zwei-zwei-zwei", kdf)
        val srv = Net.listenTcp(0)!!
        var serverErr: Throwable? = null
        val t = Thread {
            val conn = srv.accept()!!
            serverErr = runCatching { SecureChannel.handshake(Framed(conn), a.syncKey()!!, initiator = false) }.exceptionOrNull()
            conn.close()
        }.apply { start() }
        val f = Framed(Net.connect("127.0.0.1", srv.port, 3000))
        assertFailsWith<AuthException> { SecureChannel.handshake(f, c.syncKey()!!, initiator = true) }
        t.join(); srv.close()
        assertNotNull(serverErr)
    }

    @Test fun channelRoundTrip() {
        val a = store(); a.create("eins-eins-eins", kdf)
        val srv = Net.listenTcp(0)!!
        val t = Thread {
            val ch = SecureChannel.handshake(Framed(srv.accept()!!), a.syncKey()!!, initiator = false)
            ch.sendText("hallo " + ch.recvText()); ch.close()
        }.apply { start() }
        val ch = SecureChannel.handshake(Framed(Net.connect("127.0.0.1", srv.port, 3000)), a.syncKey()!!, initiator = true)
        ch.sendText("welt"); assertEquals("hallo welt", ch.recvText()); ch.close()
        t.join(); srv.close()
    }

    @Test fun discoveryPackets() {
        val k = ByteArray(32) { it.toByte() }
        val d = Discovery.discoveryKey(k)
        val dev = "00112233445566778899aabbccddeeff"
        val p = Discovery.encodeMember(dev, 48241, d, ByteArray(32), 12345)
        val a = Discovery.decode(p, p.size, d)!!
        assertEquals(dev, a.deviceId); assertEquals(48241, a.port); assertEquals(12345, a.ts)
        assertEquals(null, Discovery.decode(p, p.size, Discovery.discoveryKey(ByteArray(32))))
        val q = Discovery.encodePairing(dev, 5000, "PC")
        assertEquals("PC", Discovery.decode(q, q.size, null)!!.name)
        val qr = PairQr.encode(Pairing.newCode(), 48241, listOf("192.168.1.2"), "Büro-PC")
        assertEquals("Büro-PC", PairQr.decode(qr)!!.name)
        assertTrue(Net.isLocal("192.168.1.2") && Net.isLocal("10.0.0.1") && Net.isLocal("fd00::1") && !Net.isLocal("8.8.8.8") && !Net.isLocal("example.com"))
    }
}
