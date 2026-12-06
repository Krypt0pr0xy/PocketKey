package app.pocketkey.sync

import app.pocketkey.crypto.ctEquals
import app.pocketkey.data.JsonCfg
import app.pocketkey.data.KeySlots
import app.pocketkey.data.Record
import app.pocketkey.data.Store
import app.pocketkey.net.Datagram
import app.pocketkey.net.Framed
import app.pocketkey.net.Net
import app.pocketkey.net.TcpServer
import app.pocketkey.net.UdpSocket
import app.pocketkey.platform.Lock
import app.pocketkey.platform.nowMillis
import app.pocketkey.platform.startThread
import app.pocketkey.platform.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlin.concurrent.Volatile

data class PairOffer(val id: String, val name: String, val host: String, val port: Int, val seen: Long)

data class SyncStatus(
    val running: Boolean = false,
    val online: Map<String, Long> = emptyMap(),
    val syncing: Set<String> = emptySet(),
    val lastError: String? = null,
    val pairingCode: String? = null,
    val pairingExpires: Long = 0,
    val offers: List<PairOffer> = emptyList(),
    val tcpPort: Int = 0,
    val lastSyncAt: Long = 0,
    val lastReceived: Int = 0,
)

/**
 * Peer-to-peer-Synchronisation im lokalen Netz, ohne Server (wie PocketNote).
 * 1. Entsperrte Geräte kündigen sich alle 3 s per UDP-Broadcast an (verschlüsselt, siehe [Discovery]).
 *    Bekannte Geräte (Adresse vom letzten Abgleich) werden zusätzlich direkt angesprochen – so klappt es auch,
 *    wo Broadcasts gesperrt sind (iOS, Gäste-WLAN).
 * 2. Anderer Datenstand -> TCP-Verbindung, Handshake ([SecureChannel]: X25519 + ML-KEM-768 + Sync-Schlüssel).
 * 3. Abgleich über Versionsvektoren. Die Datensätze bleiben dabei zusätzlich mit dem Eintragsschlüssel
 *    verschlüsselt (Ende-zu-Ende), auch der Kanal selbst ist verschlüsselt.
 * Sync läuft nur, solange der Tresor entsperrt ist (der Sync-Schlüssel existiert nur dann im Speicher).
 * Schutz: nur lokale/private oder eingetragene Adressen, max. [MAX_CONN] Verbindungen, Sperre nach Fehlversuch,
 * Prüfung aller empfangenen Datensätze.
 */
class SyncService(
    private val store: Store,
    private val scope: CoroutineScope,
    private val platform: String,
    private val onStart: () -> Unit = {},
    private val onStop: () -> Unit = {},
) {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status

    private val lock = Lock()
    @Volatile private var udp: UdpSocket? = null
    @Volatile private var server: TcpServer? = null
    private val jobs = mutableListOf<Job>()
    private val busy = HashSet<String>()
    private val backoff = HashMap<String, Long>()
    private var conns = 0
    private val perIp = HashMap<String, Int>()
    private val blocked = HashMap<String, Long>()
    private val lastAnnounce = HashMap<String, Long>()
    private val announced = HashMap<String, String>()
    @Volatile private var offer: Pairing.Offer? = null
    @Volatile private var lastTs = 0L

    var vaultName: () -> String = { "PocketKey" }

    fun start() {
        if (_status.value.running) return
        onStart()
        _status.update { it.copy(running = true, lastError = null) }
        val ss = Net.listenTcp(Discovery.TCP_PORT)
        server = ss
        _status.update { it.copy(tcpPort = ss?.port ?: 0) }
        val u = Net.openUdp(Discovery.UDP_PORT)
        udp = u
        if (u == null) _status.update { it.copy(lastError = "UDP-Port belegt – Geräte werden nur über feste Adressen gefunden") }
        ss?.let { s -> startThread("pocketkey-accept") { acceptLoop(s) } }
        u?.let { x -> startThread("pocketkey-udp") { receiveLoop(x) } }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) { announce(); prune(); delay(3000) }
        }
        jobs += scope.launch(Dispatchers.IO) {
            delay(1500)
            while (isActive) { pollKnown(); delay(20_000) }
        }
    }

    fun stop() {
        jobs.forEach { it.cancel() }; jobs.clear()
        runCatching { udp?.close() }; runCatching { server?.close() }
        udp = null; server = null
        offer = null
        _status.update { SyncStatus() }
        onStop()
    }

    /** Lokale Änderung: sofort ankündigen. */
    fun localChanged() { dirty = true; scope.launch(Dispatchers.IO) { announce(); pollKnown() } }

    /** Lokale Änderung noch nicht an bekannte Geräte geschickt (dann nicht auf das Abfrage-Intervall warten). */
    @kotlin.concurrent.Volatile private var dirty = false

    private fun discKey(): ByteArray? = store.syncKey()?.let { Discovery.discoveryKey(it) }

    private fun nextTs(): Long = lock.withLock { val t = maxOf(nowMillis(), lastTs + 1); lastTs = t; t }

    private fun announce() {
        val u = udp ?: return
        val disc = discKey()
        val o = offer
        val pairing = o != null && o.active()
        if (o != null && !pairing) { offer = null; _status.update { it.copy(pairingCode = null) } }
        val port = server?.port ?: return
        val pkts = listOfNotNull(
            disc?.let { if (store.settings.syncEnabled) Discovery.encodeMember(store.device.id, port, it, store.stateHash(), nextTs()) else null },
            if (pairing) Discovery.encodePairing(o!!.offerId, port, store.device.name) else null,
        )
        if (pkts.isEmpty()) return
        val targets = Net.broadcastTargets() + manualHosts()
        for (p in pkts) for (t in targets) u.send(p, t, Discovery.UDP_PORT)
    }

    private fun prune() {
        val now = nowMillis()
        _status.update { s ->
            s.copy(
                online = s.online.filterValues { now - it < 15_000 },
                offers = s.offers.filter { now - it.seen < 10_000 },
                pairingCode = if (offer == null) null else s.pairingCode,
            )
        }
    }

    @Volatile private var manualCache: Set<String> = emptySet()
    @Volatile private var manualAt = 0L

    private fun manualHosts(): Set<String> {
        val now = nowMillis()
        if (now - manualAt > 60_000) {
            manualAt = now
            manualCache = store.settings.manualPeers.flatMap { Net.resolve(splitHost(it).first) }.toSet()
        }
        return manualCache
    }

    private fun allowed(host: String) = Net.isLocal(host) || host in manualHosts()

    private fun receiveLoop(u: UdpSocket) {
        val buf = ByteArray(2048)
        while (!u.isClosed) {
            val d = try { u.receive(buf) } catch (_: Exception) { break } ?: continue
            runCatching { onPacket(d) }
        }
    }

    private fun onPacket(d: Datagram) {
        if (!allowed(d.host)) return
        val disc = discKey()
        val a = Discovery.decode(d.data, d.len, disc) ?: return
        if (a.port !in 1..65535) return
        val now = nowMillis()
        if (!a.member) {
            if (a.deviceId == offer?.offerId) return
            val o = PairOffer(a.deviceId, a.name, d.host, a.port, now)
            _status.update { s -> s.copy(offers = (s.offers.filter { it.id != a.deviceId } + o).takeLast(10)) }
            return
        }
        if (disc == null || a.deviceId == store.device.id) return
        val fresh = lock.withLock {
            val prev = lastAnnounce[a.deviceId] ?: 0L
            if (a.ts <= prev || (lastAnnounce.size > 256 && prev == 0L)) false
            else { lastAnnounce[a.deviceId] = a.ts; announced[a.deviceId] = "${d.host}:${a.port}"; true }
        }
        if (!fresh) return
        _status.update { s -> s.copy(online = s.online + (a.deviceId to now)) }
        if (store.peers.containsKey(a.deviceId)) store.updatePeer(a.deviceId) { it.copy(lastSeen = now) }
        if (!store.settings.syncEnabled) return
        val same = ctEquals(a.state, Discovery.stateTag(disc, store.stateHash()))
        if (!same && store.device.id < a.deviceId) syncAsync(d.host, a.port, a.deviceId)
    }

    /** Bekannte Geräte direkt ansprechen (ohne Broadcast). */
    private fun pollKnown() {
        if (store.syncKey() == null || !store.settings.syncEnabled) return
        val now = nowMillis()
        for (p in store.peers.values) {
            if (p.address.isEmpty()) continue
            val (h, port) = splitHost(p.address)
            if (!dirty && now - (_status.value.online[p.id] ?: 0) < 15_000 && p.lastSync > now - 60_000) continue
            syncAsync(h, port, p.id)
        }
        for (m in store.settings.manualPeers) { val (h, port) = splitHost(m); syncAsync(h, port, null) }
    }

    private class SelfConnectionException : Exception("Verbindung zu sich selbst")

    private fun acceptLoop(s: TcpServer) {
        while (true) {
            val c = s.accept() ?: break
            val ip = c.remoteHost
            val now = nowMillis()
            val ok = lock.withLock {
                if (!allowed(ip) || (blocked[ip] ?: 0) > now || conns >= MAX_CONN || (perIp[ip] ?: 0) >= MAX_CONN_PER_IP) false
                else { conns++; perIp[ip] = (perIp[ip] ?: 0) + 1; true }
            }
            if (!ok) { c.close(); continue }
            startThread("pocketkey-conn") {
                try {
                    handleIncoming(Framed(c))
                } catch (e: Exception) {
                    if (e is AuthException || e is ProtocolException || e is kotlinx.serialization.SerializationException) {
                        lock.withLock {
                            if (blocked.size > 1024) blocked.entries.removeAll { it.value < nowMillis() }
                            blocked[ip] = nowMillis() + BLOCK_MS
                        }
                    }
                } finally {
                    c.close()
                    lock.withLock { conns--; val v = (perIp[ip] ?: 1) - 1; if (v <= 0) perIp.remove(ip) else perIp[ip] = v }
                }
            }
        }
    }

    private fun handleIncoming(f: Framed) {
        f.conn.setTimeout(10_000)
        val first = f.recvRaw(Handshake.FIRST_MAX)
        if (first.contentEquals(Pairing.MAGIC)) {
            // Falscher Code: keine Adresssperre (die Einladung zählt die Versuche selbst)
            runCatching {
                Pairing.serve(f, offer, store.slots.takeIf { store.isUnlocked }, vaultName(), store.device.id, store.device.name) { id, name, plat ->
                    offer = null
                    store.updatePeer(id) { it.copy(name = name, platform = plat, lastSeen = nowMillis(), address = "") }
                    _status.update { it.copy(pairingCode = null) }
                }
            }
            return
        }
        val key = store.syncKey() ?: return
        if (!store.settings.syncEnabled) return
        val ch = SecureChannel.handshake(f, key, initiator = false, first = first)
        try { session(ch, initiator = false, host = f.conn.remoteHost) } finally { ch.close() }
    }

    private fun isSelf(host: String, port: Int) =
        port == _status.value.tcpPort && (host.startsWith("127.") || host == "::1" || host == "localhost" || host in Net.localAddresses())

    private fun syncAsync(host: String, port: Int, peerId: String?) {
        if (isSelf(host, port)) return
        val k = peerId ?: "$host:$port"
        val go = lock.withLock {
            if ((backoff[k] ?: 0) > nowMillis() || k in busy) false else { busy += k; true }
        }
        if (!go) return
        startThread("pocketkey-sync") {
            try { syncWith(host, port) } catch (e: Exception) {
                lock.withLock { backoff[k] = nowMillis() + 15_000 }
                if (peerId == null || (_status.value.online[peerId] ?: 0) > nowMillis() - 15_000) _status.update { it.copy(lastError = describe(e)) }
            } finally { lock.withLock { busy -= k } }
        }
    }

    fun syncNow() {
        lock.withLock { backoff.clear() }
        val now = nowMillis()
        val targets = lock.withLock { announced.toMap() }
        for ((id, addr) in targets) {
            if (now - (_status.value.online[id] ?: 0) > 15_000) continue
            val (h, p) = splitHost(addr); syncAsync(h, p, id)
        }
        pollKnown()
    }

    private fun syncWith(host: String, port: Int) {
        val key = store.syncKey() ?: return
        if (!allowed(host)) throw ProtocolException("Adresse $host liegt nicht im lokalen Netz")
        val f = Framed(Net.connect(host, port, 5_000))
        val ch = try { SecureChannel.handshake(f, key, initiator = true) } catch (e: Exception) { f.close(); throw e }
        try { session(ch, initiator = true, host = host, port = port) } finally { ch.close() }
    }

    @Serializable private data class Hello(val deviceId: String, val name: String, val platform: String, val slots: String, val manifest: Map<String, Map<String, Long>>, val tcpPort: Int = 0)
    @Serializable private data class Batch(val records: List<Record> = emptyList(), val done: Boolean = false)

    private fun session(ch: SecureChannel, initiator: Boolean, host: String, port: Int = 0) {
        val me = Hello(store.device.id, store.device.name, platform, JsonCfg.encodeToString(store.slots ?: return), store.manifest(), _status.value.tcpPort)
        val peer: Hello
        if (initiator) { ch.sendText(JsonCfg.encodeToString(me)); peer = JsonCfg.decodeFromString(ch.recvText()) }
        else { peer = JsonCfg.decodeFromString(ch.recvText()); ch.sendText(JsonCfg.encodeToString(me)) }
        if (peer.deviceId == store.device.id) throw SelfConnectionException()
        if (peer.deviceId.length > 64 || peer.manifest.size > MAX_RECORDS) throw ProtocolException("ungültige Gegenstelle")
        _status.update { it.copy(syncing = it.syncing + peer.deviceId) }
        dirty = false   // ab hier geht der aktuelle Stand (Manifest) mit
        try {
            runCatching { JsonCfg.decodeFromString<KeySlots>(peer.slots) }.getOrNull()?.let { store.applyRemoteSlots(it) }
            val toSend = store.recordsFor(peer.manifest)
            var received = 0; var total = 0
            fun sendAll() {
                for (chunk in toSend.chunked(200)) ch.sendText(JsonCfg.encodeToString(Batch(chunk)))
                ch.sendText(JsonCfg.encodeToString(Batch(done = true)))
            }
            fun recvAll() {
                while (true) {
                    val b = JsonCfg.decodeFromString<Batch>(ch.recvText())
                    if (b.records.size > 1000) throw ProtocolException("zu viele Datensätze")
                    total += b.records.size
                    if (total > MAX_RECORDS) throw ProtocolException("zu viele Datensätze")
                    val ok = b.records.filter { valid(it) }
                    if (ok.isNotEmpty()) received += store.applyRemote(ok)
                    if (b.done) break
                }
            }
            if (initiator) { sendAll(); recvAll() } else { recvAll(); sendAll() }
            val now = nowMillis()
            store.updatePeer(peer.deviceId) {
                it.copy(name = peer.name.take(60), platform = peer.platform.take(20), lastSync = now, lastSeen = now,
                    address = when {
                        initiator -> "$host:$port"
                        // Gegenstelle hat sich authentisch gemeldet: ihre Adresse merken (iOS ohne Broadcast wird so erreichbar)
                        peer.tcpPort in 1..65535 && Net.isLocal(host) && !host.startsWith("127.") && host != "::1" -> "$host:${peer.tcpPort}"
                        else -> it.address
                    })
            }
            _status.update { it.copy(lastSyncAt = now, lastReceived = received, lastError = null, online = it.online + (peer.deviceId to now)) }
        } finally {
            _status.update { it.copy(syncing = it.syncing - peer.deviceId) }
        }
    }

    // ---------- Kopplung ----------

    /** Dieses (entsperrte) Gerät nimmt 5 Minuten lang ein neues Gerät auf. */
    fun startPairing(): String {
        val code = Pairing.newCode()
        val exp = nowMillis() + 5 * 60_000
        offer = Pairing.Offer(code, exp)
        _status.update { it.copy(pairingCode = code, pairingExpires = exp) }
        scope.launch(Dispatchers.IO) { announce() }
        return code
    }

    fun stopPairing() { offer = null; _status.update { it.copy(pairingCode = null) } }

    /** Neues Gerät: Schlüsselfächer holen. Danach Master-Passwort eingeben -> Sync holt die Einträge. */
    suspend fun join(hosts: List<String>, port: Int, code: String): Pairing.Result = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (h in hosts.distinct()) {
            try {
                val r = Pairing.join(h, port, code, store.device.id, store.device.name, platform)
                store.setPendingJoin(r.slots)
                store.clearPeers()
                store.updatePeer(r.peerId) { it.copy(name = r.peerName, address = "$h:$port", lastSeen = nowMillis()) }
                lock.withLock { backoff.clear() }
                return@withContext r
            } catch (e: Exception) { last = e }
        }
        throw last ?: ProtocolException("Kein Gerät angegeben")
    }

    private fun describe(e: Throwable): String = when (e) {
        is AuthException -> "Ein Gerät gehört nicht zu deinem Tresor (ignoriert)"
        is ProtocolException -> e.message ?: "Protokollfehler"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Verbindung fehlgeschlagen"
    }

    companion object {
        const val MAX_CONN = 8
        const val MAX_CONN_PER_IP = 2
        const val BLOCK_MS = 30_000L
        const val MAX_RECORDS = 100_000
        private val HEX = Regex("^[0-9a-f]{32}$")

        /** Empfangenen Datensatz prüfen (auch Geräte desselben Tresors dürfen nichts Kaputtes einschleusen). */
        fun valid(r: Record): Boolean =
            HEX.matches(r.id) && r.blob.length <= 4_000_000 && r.vv.size <= 256 && r.vv.all { (k, v) -> k.length <= 64 && v >= 0 } &&
                (r.deleted || r.blob.isNotEmpty())

        fun splitHost(p: String): Pair<String, Int> {
            val t = p.trim()
            val i = t.lastIndexOf(':')
            return if (i > 0 && t.indexOf(':') == i && t.substring(i + 1).toIntOrNull() != null) t.substring(0, i) to t.substring(i + 1).toInt()
            else t.removePrefix("[").substringBefore("]") to (t.substringAfter("]:", "").toIntOrNull() ?: Discovery.TCP_PORT)
        }
    }
}
