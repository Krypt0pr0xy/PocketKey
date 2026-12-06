package app.pocketkey

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.pocketkey.crypto.wipe
import app.pocketkey.data.Entry
import app.pocketkey.data.Kdf
import app.pocketkey.data.Overview
import app.pocketkey.data.Settings
import app.pocketkey.data.Store
import app.pocketkey.data.WrongPasswordException
import app.pocketkey.platform.PlatformServices
import app.pocketkey.platform.nowMillis
import app.pocketkey.sync.SyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val label: String) { VAULT("Tresor"), GENERATOR("Generator"), SYNC("Sync"), SETTINGS("Einstellungen") }

/** Filter der Eintragsliste. */
enum class Filter(val label: String) {
    ALL("Alle Einträge"), FAVORITES("Favoriten"), LOGINS("Logins"), NOTES("Sichere Notizen"), CARDS("Karten"),
    IDENTITIES("Identitäten"), WIFI("WLAN"), TOTP("Zwei-Faktor-Codes"), WEAK("Schwache Passwörter"), REUSED("Mehrfach verwendet"), TRASH("Papierkorb"),
}

/** Zustand der App (gemeinsam für alle Plattformen). */
class AppState(val store: Store, val scope: CoroutineScope, val services: PlatformServices, onNetStart: () -> Unit = {}, onNetStop: () -> Unit = {}) {
    val sync = SyncService(store, scope, services.platform, onNetStart, onNetStop)

    var settings by mutableStateOf(store.settings); private set
    var device by mutableStateOf(store.device)
    /** Erhöht sich bei jeder Änderung des Tresors (Oberfläche liest daraus neu). */
    var rev by mutableLongStateOf(0L); private set
    var unlocked by mutableStateOf(false); private set
    var hasVault by mutableStateOf(store.hasVault); private set
    var pendingJoin by mutableStateOf(store.isPendingJoin); private set

    var tab by mutableStateOf(Tab.VAULT)
    var filter by mutableStateOf(Filter.ALL)
    var folder by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var selected by mutableStateOf<String?>(null)
    /** Eintrag im Bearbeitungsmodus (null = Ansicht). "" = neuer Eintrag. */
    var editing by mutableStateOf<String?>(null)
    var newType by mutableStateOf(app.pocketkey.data.EntryType.LOGIN)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    private var lastActivity = nowMillis()
    private var clipJob: Job? = null
    /** Externe Aktivität (Dateiauswahl, QR-Scanner, Fingerabdruck) läuft: nicht wegen Hintergrund sperren. */
    var externalActivity = false

    init {
        store.onChange = { remote ->
            scope.launch(Dispatchers.Main) {
                rev++
                unlocked = store.isUnlocked
                hasVault = store.hasVault
                pendingJoin = store.isPendingJoin
                if (selected != null && store.isUnlocked && store.entry(selected!!) == null) selected = null
            }
            if (!remote) sync.localChanged()
        }
        sync.vaultName = { "PocketKey" }
        // Auto-Sperre
        scope.launch {
            while (true) {
                delay(5_000)
                val s = settings.lockAfterSec
                if (unlocked && s > 0 && nowMillis() - lastActivity > s * 1000L) lock("Automatisch gesperrt")
            }
        }
        services.setSecureScreen(settings.blockScreenshots)
    }

    fun touch() { lastActivity = nowMillis() }

    fun start() { sync.start() }
    fun stop() { sync.stop() }

    // ---------- Entsperren ----------

    suspend fun create(password: String, kdf: Kdf = Kdf.STANDARD) = work {
        store.create(password, kdf)
        afterUnlock()
    }

    /** Master-Passwort prüfen (Argon2id läuft im Hintergrund). Liefert Fehlermeldung oder null. */
    suspend fun unlock(password: String): String? = try {
        work { store.unlock(password) }
        afterUnlock(); null
    } catch (e: WrongPasswordException) { "Falsches Master-Passwort" } catch (e: Exception) { e.message ?: "Fehler" }

    suspend fun unlockRecovery(code: String): String? = try {
        work { store.unlockRecovery(code) }
        afterUnlock(); null
    } catch (e: WrongPasswordException) { "Wiederherstellungsschlüssel ungültig" } catch (e: Exception) { e.message ?: "Fehler" }

    suspend fun unlockBiometric(): String? {
        externalActivity = true
        val mk = try { services.biometricUnlock() } finally { externalActivity = false } ?: return "Abgebrochen"
        return try {
            work { store.unlockWithMaster(mk) }
            afterUnlock(); null
        } catch (e: Exception) {
            services.biometricClear(); updateSettings(settings.copy(biometric = false))
            "Fingerabdruck-Entsperren ungültig – bitte Master-Passwort eingeben"
        } finally { mk.wipe() }
    }

    private fun afterUnlock() {
        unlocked = store.isUnlocked
        hasVault = store.hasVault
        pendingJoin = store.isPendingJoin
        touch()
        rev++
        store.purgeOldTrash()
        sync.localChanged()
        sync.syncNow()
    }

    fun lock(reason: String? = null) {
        if (!store.isUnlocked) return
        sync.stopPairing()
        store.lock()
        unlocked = false
        selected = null; editing = null; query = ""
        clipJob?.cancel()
        if (reason != null) message = reason
    }

    /** App geht in den Hintergrund (Handy) bzw. wird minimiert. */
    fun onBackground() { if (settings.lockOnBackground && !externalActivity) lock() }

    private suspend fun <T> work(block: () -> T): T {
        busy = true
        try { return withContext(Dispatchers.IO) { block() } } finally { busy = false }
    }

    // ---------- Einträge ----------

    fun overview(): List<Overview> = store.overview()

    fun visibleEntries(): List<Overview> {
        val all = overview()
        val reused = all.filter { it.pwTag.isNotEmpty() && it.trashed == 0L }.groupBy { it.pwTag }.filterValues { it.size > 1 }.keys
        val q = query.trim().lowercase()
        return all.filter { o ->
            val live = o.trashed == 0L
            val inFilter = when (filter) {
                Filter.ALL -> live
                Filter.FAVORITES -> live && o.favorite
                Filter.LOGINS -> live && o.type == app.pocketkey.data.EntryType.LOGIN
                Filter.NOTES -> live && o.type == app.pocketkey.data.EntryType.NOTE
                Filter.CARDS -> live && o.type == app.pocketkey.data.EntryType.CARD
                Filter.IDENTITIES -> live && o.type == app.pocketkey.data.EntryType.IDENTITY
                Filter.WIFI -> live && o.type == app.pocketkey.data.EntryType.WIFI
                Filter.TOTP -> live && o.hasTotp
                Filter.WEAK -> live && o.pwScore in 0..1
                Filter.REUSED -> live && o.pwTag in reused
                Filter.TRASH -> !live
            }
            inFilter && (folder == null || o.folder == folder) &&
                (q.isEmpty() || o.title.lowercase().contains(q) || o.username.lowercase().contains(q) || o.url.lowercase().contains(q) ||
                    o.tags.any { it.lowercase().contains(q) } || o.folder.lowercase().contains(q))
        }.sortedWith(compareByDescending<Overview> { it.favorite && filter != Filter.TRASH }.thenBy { it.title.lowercase() })
    }

    fun counts(): Map<Filter, Int> {
        val all = overview()
        val live = all.filter { it.trashed == 0L }
        val reused = live.filter { it.pwTag.isNotEmpty() }.groupBy { it.pwTag }.filterValues { it.size > 1 }.values.sumOf { it.size }
        return mapOf(
            Filter.ALL to live.size, Filter.FAVORITES to live.count { it.favorite }, Filter.TOTP to live.count { it.hasTotp },
            Filter.WEAK to live.count { it.pwScore in 0..1 }, Filter.REUSED to reused, Filter.TRASH to all.size - live.size,
        )
    }

    fun folders(): List<String> = overview().filter { it.trashed == 0L && it.folder.isNotBlank() }.map { it.folder }.distinct().sortedBy { it.lowercase() }

    fun entry(id: String): Entry? = store.entry(id)

    fun save(id: String?, e: Entry): String = store.save(id, e).also { selected = it; editing = null }

    fun trash(id: String) { store.trash(id); if (selected == id) selected = null; message = "In den Papierkorb verschoben" }
    fun restore(id: String) { store.restore(id); message = "Wiederhergestellt" }
    fun deleteForever(id: String) { store.deleteForever(listOf(id)); if (selected == id) selected = null; message = "Endgültig gelöscht" }
    fun emptyTrash() { store.deleteForever(overview().filter { it.trashed > 0 }.map { it.id }); selected = null; message = "Papierkorb geleert" }

    /** In die Zwischenablage kopieren und nach der eingestellten Zeit wieder leeren. */
    fun copy(text: String, what: String, sensitive: Boolean = true) {
        if (text.isEmpty()) return
        services.copy(text, sensitive)
        val sec = settings.clipboardClearSec
        message = if (sensitive && sec > 0) "$what kopiert · wird in $sec s gelöscht" else "$what kopiert"
        clipJob?.cancel()
        if (sensitive && sec > 0) clipJob = scope.launch { delay(sec * 1000L); services.clearClipboardIf(text) }
    }

    fun updateSettings(s: Settings) {
        val old = settings
        settings = s; store.updateSettings(s)
        if (old.blockScreenshots != s.blockScreenshots) services.setSecureScreen(s.blockScreenshots)
        if (old.syncEnabled != s.syncEnabled && s.syncEnabled) sync.syncNow()
    }

    fun renameDevice(n: String) { device = store.renameDevice(n) }

    suspend fun enableBiometric(): Boolean {
        val mk = store.masterKeyForQuickUnlock() ?: return false
        externalActivity = true
        val ok = try { services.biometricEnroll(mk) } finally { mk.wipe(); externalActivity = false }
        if (ok) updateSettings(settings.copy(biometric = true))
        return ok
    }

    fun disableBiometric() { services.biometricClear(); updateSettings(settings.copy(biometric = false)) }

    suspend fun changePassword(newPw: String, kdf: Kdf) = work { store.changePassword(newPw, kdf) }.also {
        // Fingerabdruck bleibt gültig (Tresorschlüssel unverändert)
        message = "Master-Passwort geändert – gilt nach dem nächsten Abgleich auf allen Geräten"
    }

    suspend fun rotateVaultKey(password: String) {
        work { store.rotateVaultKey(password) }
        services.biometricClear(); updateSettings(settings.copy(biometric = false))
        sync.stop(); sync.start()
        message = "Tresorschlüssel erneuert – andere Geräte bitte neu koppeln"
        refresh()
    }

    fun refresh() { rev++; unlocked = store.isUnlocked; hasVault = store.hasVault; pendingJoin = store.isPendingJoin }
}
