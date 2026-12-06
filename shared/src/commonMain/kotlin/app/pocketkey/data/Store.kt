package app.pocketkey.data

import app.pocketkey.crypto.Crypto
import app.pocketkey.crypto.wipe
import app.pocketkey.platform.Lock
import app.pocketkey.platform.defaultDeviceName
import app.pocketkey.platform.nowMillis
import app.pocketkey.platform.protectFile
import app.pocketkey.platform.withLock
import kotlinx.serialization.encodeToString
import kotlin.concurrent.Volatile
import okio.FileSystem
import okio.Path

/**
 * Lokaler Speicher, kein Server.
 * - vault.pkv: Schlüsselfächer + verschlüsselte Datensätze (siehe [VaultCrypto]); vault.pkv.bak = vorherige Fassung
 * - device.json, settings.json, peers.json: keine Geheimnisse
 * - pending.json: Schlüsselfächer eines gerade gekoppelten Tresors, bis das Master-Passwort eingegeben wurde
 * Entsperrt hält der Speicher die Schlüssel und eine Übersicht (ohne Passwörter) im Arbeitsspeicher;
 * einzelne Einträge werden erst beim Öffnen entschlüsselt.
 */
class Store(val dir: Path, private val fs: FileSystem = FileSystem.SYSTEM) {
    private val lock = Lock()
    private val vaultPath = dir / "vault.pkv"
    private val backupPath = dir / "vault.pkv.bak"
    private val pendingPath = dir / "pending.json"

    @Volatile var onChange: ((remote: Boolean) -> Unit)? = null

    val device: DeviceInfo
    var settings: Settings = Settings(); private set
    var peers: Map<String, Peer> = emptyMap(); private set

    /** Schlüsselfächer der Tresordatei (auch gesperrt lesbar), null = noch kein Tresor. */
    var slots: KeySlots? = null; private set
    private var file: VaultFileJson? = null
    private var keys: VaultKeys? = null
    private val records = HashMap<String, Record>()
    private var overviewCache: List<Overview>? = null

    /** Wird bei jeder Änderung erhöht (Oberfläche beobachtet sie). */
    @Volatile var revision = 0L; private set

    init {
        fs.createDirectories(dir)
        device = read<DeviceInfo>("device.json") ?: DeviceInfo(Crypto.random(16).toHexString(), defaultDeviceName()).also { write("device.json", JsonCfg.encodeToString(it)) }
        settings = read<Settings>("settings.json") ?: Settings()
        peers = (read<List<Peer>>("peers.json") ?: emptyList()).associateBy { it.id }
        reloadSlots()
    }

    private fun reloadSlots() {
        val text = readText(vaultPath) ?: readText(backupPath)
        if (text != null) {
            val (f, s) = VaultCrypto.readSlots(text)
            file = f; slots = s
        } else {
            file = null
            slots = readText(pendingPath)?.let { runCatching { JsonCfg.decodeFromString<KeySlots>(it) }.getOrNull() }
        }
    }

    private fun readText(p: Path): String? = runCatching { if (fs.exists(p)) fs.read(p) { readUtf8() } else null }.getOrNull()

    private inline fun <reified T> read(name: String): T? = readText(dir / name)?.let { runCatching { JsonCfg.decodeFromString<T>(it) }.getOrNull() }

    private fun write(name: String, text: String) = atomicWrite(dir / name, text)

    private fun atomicWrite(p: Path, text: String) {
        val tmp = p.parent!! / ("." + p.name + ".tmp")
        fs.write(tmp) { writeUtf8(text) }
        restrictFile(tmp)
        fs.atomicMove(tmp, p)
    }

    private fun restrictFile(p: Path) = protectFile(p.toString())

    // ---------- Zustand ----------

    val hasVault get() = slots != null
    val isPendingJoin get() = file == null && slots != null
    val isUnlocked get() = lock.withLock { keys != null }
    val vaultId get() = slots?.vaultId

    /** Sync-Schlüssel (nur entsperrt). */
    fun syncKey(): ByteArray? = lock.withLock { keys?.syncKey?.copyOf() }

    private fun changed(remote: Boolean) {
        overviewCache = null
        revision++
        onChange?.invoke(remote)
    }

    // ---------- Anlegen / Entsperren / Sperren ----------

    fun create(password: String, kdf: Kdf = Kdf.STANDARD) {
        lock.withLock {
            check(slots == null || isPendingJoin) { "Tresor existiert bereits" }
            val (s, k) = VaultCrypto.create(password, kdf, device.name, nowMillis())
            slots = s; keys = k; records.clear()
            persist()
            runCatching { fs.delete(pendingPath) }
        }
        changed(false)
    }

    fun unlock(password: String) {
        val s = slots ?: error("Kein Tresor")
        open(VaultCrypto.unlock(s, password))
    }

    fun unlockRecovery(code: String) {
        val s = slots ?: error("Kein Tresor")
        open(VaultCrypto.unlockRecovery(s, code))
    }

    /** Entsperren mit dem (per Fingerabdruck freigegebenen) Tresorschlüssel. */
    fun unlockWithMaster(mk: ByteArray) {
        val s = slots ?: error("Kein Tresor")
        open(VaultKeys(s.vaultId, mk.copyOf()))
    }

    private fun open(k: VaultKeys) {
        lock.withLock {
            val f = file
            val list = if (f != null) {
                try { VaultCrypto.decodeRecords(k, f) } catch (e: Exception) {
                    // Hauptdatei beschädigt? Sicherung versuchen
                    val b = readText(backupPath)?.let { VaultCrypto.readSlots(it).first } ?: run { k.wipe(); throw e }
                    try { VaultCrypto.decodeRecords(k, b) } catch (e2: Exception) { k.wipe(); throw e }
                }
            } else emptyList()
            keys?.wipe()
            keys = k
            records.clear()
            for (r in list) records[r.id] = r
            if (f == null) { persist(); runCatching { fs.delete(pendingPath) } }
        }
        changed(false)
    }

    /** Sperren: Schlüssel überschreiben, Übersicht verwerfen. */
    fun lock() {
        lock.withLock {
            keys?.wipe(); keys = null
            records.clear()
            overviewCache = null
        }
        revision++
        onChange?.invoke(false)
    }

    /** Tresorschlüssel für das biometrische Entsperren (wird vom Aufrufer plattformgeschützt gespeichert). */
    fun masterKeyForQuickUnlock(): ByteArray? = lock.withLock { keys?.master() }

    private fun persist() {
        val k = keys ?: return
        val s = slots ?: return
        val text = VaultCrypto.encodeFile(k, s, records.values)
        if (fs.exists(vaultPath)) runCatching { fs.copy(vaultPath, backupPath); restrictFile(backupPath) }
        atomicWrite(vaultPath, text)
        file = VaultCrypto.readSlots(text).first
    }

    // ---------- Master-Passwort / Wiederherstellung ----------

    fun changePassword(newPassword: String, kdf: Kdf = slots?.kdf ?: Kdf.STANDARD) {
        lock.withLock {
            val k = keys ?: error("gesperrt")
            val s = slots ?: error("kein Tresor")
            val mk = k.master()
            try { slots = VaultCrypto.wrap(s.vaultId, mk, newPassword, kdf, device.name, nowMillis(), s.recovery) } finally { mk.wipe() }
            persist()
        }
        changed(false)
    }

    /**
     * Tresorschlüssel erneuern (nach Verlust/Diebstahl eines Geräts): neuer zufälliger Tresorschlüssel und neue Tresor-ID,
     * alle Einträge neu verschlüsselt, Papierkorb-Grabsteine, Wiederherstellungsschlüssel und gekoppelte Geräte verworfen.
     * Alte Geräte (und alte Sicherungen) können danach nichts Neues mehr entschlüsseln oder abgleichen.
     */
    fun rotateVaultKey(password: String, kdf: Kdf = slots?.kdf ?: Kdf.STANDARD) {
        lock.withLock {
            val old = keys ?: error("gesperrt")
            val s = slots ?: error("kein Tresor")
            VaultCrypto.unlock(s, password).wipe()          // wirft bei falschem Passwort
            val (ns, nk) = VaultCrypto.create(password, kdf, device.name, nowMillis())
            val now = nowMillis()
            val fresh = HashMap<String, Record>()
            for (r in records.values) {
                if (r.deleted) continue
                val e = VaultCrypto.openEntry(old, r) ?: continue
                fresh[r.id] = Record(r.id, mapOf(device.id to 1L), now, false, VaultCrypto.sealEntry(nk, r.id, e))
            }
            slots = ns; keys = nk; old.wipe()
            records.clear(); records.putAll(fresh)
            overviewCache = null
            persist()
            runCatching { fs.delete(backupPath) }        // Sicherungskopie mit altem Schlüssel entfernen
            peers = emptyMap(); write("peers.json", "[]")
        }
        changed(false)
    }

    /** Neuen Wiederherstellungsschlüssel erzeugen (der alte wird ungültig). Ergebnis: Code zum Aufschreiben. */
    fun createRecoveryCode(): String {
        val code = lock.withLock {
            val k = keys ?: error("gesperrt")
            val s = slots ?: error("kein Tresor")
            val (c, slot) = VaultCrypto.newRecovery(k)
            slots = s.copy(recovery = slot, changed = nowMillis(), changedBy = device.name)
            persist()
            c
        }
        changed(false)
        return code
    }

    fun removeRecoveryCode() {
        lock.withLock {
            val s = slots ?: return
            slots = s.copy(recovery = "", changed = nowMillis(), changedBy = device.name)
            persist()
        }
        changed(false)
    }

    /** Schlüsselfächer eines anderen Geräts übernehmen, wenn neuer (gleicher Tresor). */
    fun applyRemoteSlots(remote: KeySlots): Boolean {
        val applied = lock.withLock {
            val s = slots ?: return false
            if (remote.vaultId != s.vaultId || !remote.kdf.acceptable()) return false
            if (remote.changed <= s.changed) return false
            // Muss denselben Tresorschlüssel enthalten: wir können es nicht ohne Passwort prüfen, aber
            // nur authentisierte Geräte desselben Tresors (Sync-Schlüssel aus MK) können Fächer schicken.
            slots = remote
            persist()
            true
        }
        if (applied) changed(true)
        return applied
    }

    /** Neues Gerät: Fächer aus der Kopplung speichern; Daten kommen nach dem Entsperren per Sync. */
    fun setPendingJoin(s: KeySlots) {
        lock.withLock {
            check(file == null) { "Auf diesem Gerät gibt es bereits einen Tresor" }
            atomicWrite(pendingPath, JsonCfg.encodeToString(s))
            slots = s
        }
        changed(false)
    }

    fun cancelPendingJoin() {
        lock.withLock { if (file == null) { runCatching { fs.delete(pendingPath) }; slots = null } }
        changed(false)
    }

    /** Tresor auf diesem Gerät löschen (z. B. nach Neuanfang). Andere Geräte behalten ihn. */
    fun deleteLocalVault() {
        lock.withLock {
            keys?.wipe(); keys = null; records.clear()
            for (p in listOf(vaultPath, backupPath, pendingPath)) runCatching { fs.delete(p) }
            file = null; slots = null
        }
        clearPeers()
        changed(false)
    }

    // ---------- Einträge ----------

    private fun requireKeys() = keys ?: throw IllegalStateException("Tresor ist gesperrt")

    fun overview(): List<Overview> = lock.withLock {
        overviewCache?.let { return it }
        val k = keys ?: return emptyList()
        val list = records.values.filter { !it.deleted }.mapNotNull { r ->
            val e = VaultCrypto.openEntry(k, r) ?: return@mapNotNull null
            Overview(
                r.id, e.type, e.title, e.username, e.urls.firstOrNull() ?: "", e.tags, e.folder, e.favorite, e.totp.isNotBlank(), e.trashed, e.modified,
                if (e.password.isEmpty()) "" else Crypto.hmac(k.tagKey, e.password.encodeToByteArray()).copyOf(12).toHexString(),
                if (e.password.isEmpty()) -1 else Strength.score(e.password),
            )
        }.sortedWith(compareBy<Overview> { it.title.lowercase() }.thenBy { it.id })
        overviewCache = list
        list
    }

    fun entry(id: String): Entry? = lock.withLock { val k = keys ?: return null; records[id]?.let { VaultCrypto.openEntry(k, it) } }

    private fun bump(id: String, old: Record?, blob: String, deleted: Boolean = false): Record {
        val vv = old?.vv ?: emptyMap()
        return Record(id, vv + (device.id to ((vv[device.id] ?: 0) + 1)), nowMillis(), deleted, blob)
    }

    /** Speichert einen Eintrag (neu, wenn [id] null) und liefert die ID. Passwortänderungen landen im Verlauf. */
    fun save(id: String?, e: Entry): String {
        val newId = lock.withLock {
            val k = requireKeys()
            val newId = id ?: Crypto.random(16).toHexString()
            val old = records[newId]
            val prev = old?.let { VaultCrypto.openEntry(k, it) }
            val now = nowMillis()
            var hist = e.history
            if (prev != null && prev.password.isNotEmpty() && prev.password != e.password) hist = (listOf(PwHistory(prev.password, now)) + hist).take(20)
            val final = e.copy(created = if (e.created == 0L) now else e.created, modified = now, history = hist)
            records[newId] = bump(newId, old, VaultCrypto.sealEntry(k, newId, final))
            persist()
            newId
        }
        changed(false)
        return newId
    }

    fun trash(id: String) { entry(id)?.let { save(id, it.copy(trashed = nowMillis())) } }
    fun restore(id: String) { entry(id)?.let { save(id, it.copy(trashed = 0)) } }

    /** Endgültig löschen: Grabstein ohne Inhalt (wird an andere Geräte verteilt). */
    fun deleteForever(ids: Collection<String>) {
        if (ids.isEmpty()) return
        lock.withLock {
            requireKeys()
            for (id in ids) { val old = records[id] ?: continue; records[id] = bump(id, old, "", deleted = true) }
            persist()
        }
        changed(false)
    }

    /** Mehrere neue Einträge auf einmal (Import). */
    fun importAll(list: List<Entry>): Int {
        if (list.isEmpty()) return 0
        lock.withLock {
            val k = requireKeys()
            val now = nowMillis()
            for (e in list) {
                val id = Crypto.random(16).toHexString()
                records[id] = bump(id, null, VaultCrypto.sealEntry(k, id, e.copy(created = if (e.created == 0L) now else e.created, modified = now)))
            }
            persist()
        }
        changed(false)
        return list.size
    }

    /** Papierkorb: Einträge, die länger als 30 Tage drin liegen, endgültig löschen. */
    fun purgeOldTrash(days: Int = 30) {
        val limit = nowMillis() - days * 86_400_000L
        deleteForever(overview().filter { it.trashed in 1 until limit }.map { it.id })
    }

    // ---------- Sync ----------

    fun manifest(): Map<String, Map<String, Long>> = lock.withLock { records.mapValues { it.value.vv } }

    fun recordsFor(theirs: Map<String, Map<String, Long>>): List<Record> = lock.withLock {
        records.values.filter { mine ->
            val t = theirs[mine.id] ?: return@filter true
            val o = compareVv(mine.vv, t)
            o == Order.AFTER || o == Order.CONCURRENT
        }
    }

    /**
     * Datensätze eines anderen Geräts übernehmen. Neuere ersetzen ältere; bei gleichzeitigen Änderungen
     * bleibt die eigene Fassung und die andere wird als Kopie "(Konflikt)" angelegt – nichts geht verloren.
     */
    fun applyRemote(remote: List<Record>): Int {
        var n = 0
        lock.withLock {
            val k = requireKeys()
            for (r in remote) {
                // Nur Datensätze dieses Tresors annehmen (Blob muss sich mit unserem Schlüssel öffnen lassen)
                val remoteEntry = if (r.deleted) null else (VaultCrypto.openEntry(k, r) ?: continue)
                val mine = records[r.id]
                if (mine == null) { records[r.id] = if (r.deleted) r.copy(blob = "") else r; n++; continue }
                when (compareVv(mine.vv, r.vv)) {
                    Order.BEFORE -> { records[r.id] = if (r.deleted) r.copy(blob = "") else r; n++ }
                    Order.CONCURRENT -> {
                        val merged = mergeVv(mine.vv, r.vv)
                        val myEntry = VaultCrypto.openEntry(k, mine)
                        when {
                            mine.deleted && r.deleted -> records[r.id] = mine.copy(vv = merged)
                            mine.deleted -> records[r.id] = r.copy(vv = merged)              // Änderung schlägt Löschung
                            r.deleted -> records[r.id] = mine.copy(vv = merged + (device.id to ((merged[device.id] ?: 0) + 1)))
                            myEntry == remoteEntry -> records[r.id] = mine.copy(vv = merged)
                            else -> {
                                // Deterministisch: der Datensatz mit kleinerem Blob-Hash bleibt unter der ID, der andere wird Kopie
                                val keepMine = Crypto.sha256(mine.blob.encodeToByteArray()).toHexString() <= Crypto.sha256(r.blob.encodeToByteArray()).toHexString()
                                val (keep, copyE) = if (keepMine) mine to remoteEntry!! else r to myEntry!!
                                records[r.id] = keep.copy(vv = merged)
                                val cid = Crypto.sha256((r.id + "|" + (if (keepMine) r.blob else mine.blob)).encodeToByteArray()).copyOf(16).toHexString()
                                if (records[cid] == null) {
                                    val ce = copyE.copy(title = copyE.title + " (Konflikt)")
                                    records[cid] = Record(cid, mapOf(device.id to 1L), nowMillis(), false, VaultCrypto.sealEntry(k, cid, ce))
                                }
                            }
                        }
                        n++
                    }
                    else -> {}
                }
            }
            if (n > 0) persist()
        }
        if (n > 0) changed(true)
        return n
    }

    // ---------- Einstellungen / Geräte ----------

    fun updateSettings(s: Settings) { settings = s; write("settings.json", JsonCfg.encodeToString(s)) }

    fun renameDevice(name: String): DeviceInfo {
        val d = device.copy(name = name.trim().take(60).ifEmpty { device.name })
        write("device.json", JsonCfg.encodeToString(d))
        return d
    }

    fun updatePeer(id: String, f: (Peer) -> Peer) {
        lock.withLock {
            if (id == device.id || id.length > 64) return
            if (!peers.containsKey(id) && peers.size >= 64) return
            val p = f(peers[id] ?: Peer(id))
            peers = peers + (id to p)
            write("peers.json", JsonCfg.encodeToString(peers.values.toList()))
        }
    }

    fun removePeer(id: String) { lock.withLock { peers = peers - id; write("peers.json", JsonCfg.encodeToString(peers.values.toList())) } }

    fun clearPeers() { lock.withLock { peers = emptyMap(); write("peers.json", "[]") } }

    /** Kurzer Fingerabdruck des Datenstands für die Ankündigung (gleich = nichts abzugleichen). */
    fun stateHash(): ByteArray = lock.withLock {
        val sb = StringBuilder()
        sb.append("slots=").append(slots?.changed ?: 0).append(';')
        for ((id, r) in records.toList().sortedBy { it.first }) {
            sb.append(id).append('=')
            r.vv.toList().sortedBy { it.first }.forEach { (d, v) -> sb.append(d).append(':').append(v).append(',') }
            sb.append(';')
        }
        Crypto.sha256(sb.toString().encodeToByteArray())
    }
}
