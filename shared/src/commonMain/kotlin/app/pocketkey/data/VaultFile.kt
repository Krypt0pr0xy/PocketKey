package app.pocketkey.data

import app.pocketkey.crypto.Crypto
import app.pocketkey.crypto.concat
import app.pocketkey.crypto.engine
import app.pocketkey.crypto.wipe
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Argon2id-Parameter (Speicher in KiB). */
@Serializable
data class Kdf(val alg: String = "argon2id", val m: Int = 128 * 1024, val t: Int = 3, val p: Int = 4) {
    /** Mindestwerte: schützt vor einem manipulierten (abgeschwächten) Schlüsselfach. */
    fun acceptable() = alg == "argon2id" && m >= 64 * 1024 && t >= 2 && p in 1..16 && m <= 4 * 1024 * 1024 && t <= 50

    companion object {
        val STANDARD = Kdf()                       // 128 MiB, 3 Durchläufe (über OWASP-Empfehlung)
        val HIGH = Kdf(m = 256 * 1024, t = 4)       // 256 MiB
        val VERY_HIGH = Kdf(m = 512 * 1024, t = 5)  // 512 MiB (nur PC/neue Handys)
    }
}

/**
 * Schlüsselfächer: der zufällige 256-Bit-Tresorschlüssel (MK) ist hier mehrfach verpackt.
 * - Passwort: KEK = Argon2id(Master-Passwort, Salt); MK mit XChaCha20-Poly1305 verpackt, AAD = Parameter
 * - Wiederherstellung (optional): KEK = HKDF(256-Bit-Wiederherstellungsschlüssel)
 * Wird synchronisiert (neuestes [changed] gewinnt): ein neues Master-Passwort gilt so auf allen Geräten.
 */
@Serializable
data class KeySlots(
    val vaultId: String,
    val kdf: Kdf,
    val salt: String,
    val wrapped: String,
    val recovery: String = "",
    val changed: Long = 0,
    val changedBy: String = "",
)

/** Datei vault.pkv. [slots] als exakter Text, damit er als AAD der Daten dient (kein Austausch möglich). */
@Serializable
data class VaultFileJson(
    val format: String = FORMAT,
    val version: Int = 1,
    val slots: String,
    val data: String,
) {
    companion object { const val FORMAT = "pocketkey-vault" }
}

class WrongPasswordException : Exception("Falsches Master-Passwort")
class VaultCorruptException(msg: String) : Exception(msg)

/** Entsperrte Schlüssel. [wipe] überschreibt sie beim Sperren. */
class VaultKeys(val vaultId: String, private val mk: ByteArray) {
    val itemKey = Crypto.hkdf(mk, vaultId.encodeToByteArray(), "pocketkey item v1", 32)
    val fileKey = Crypto.hkdf(mk, vaultId.encodeToByteArray(), "pocketkey file v1", 32)
    val syncKey = Crypto.hkdf(mk, vaultId.encodeToByteArray(), "pocketkey sync v1", 32)
    /** Nur im Speicher: Fingerabdrücke von Passwörtern (doppelte erkennen), nicht umkehrbar. */
    val tagKey = Crypto.hkdf(mk, vaultId.encodeToByteArray(), "pocketkey pwtag v1", 32)

    fun master(): ByteArray = mk.copyOf()

    fun wipe() { mk.wipe(); itemKey.wipe(); fileKey.wipe(); syncKey.wipe(); tagKey.wipe() }
}

object VaultCrypto {
    private fun slotAad(vaultId: String, kdf: Kdf, salt: String) =
        "pocketkey slot v1|$vaultId|${kdf.alg}|${kdf.m}|${kdf.t}|${kdf.p}|$salt".encodeToByteArray()

    private fun kek(password: String, kdf: Kdf, salt: ByteArray): ByteArray {
        val pw = password.encodeToByteArray()
        try { return engine.argon2id(pw, salt, kdf.m, kdf.t, kdf.p, 32) } finally { pw.wipe() }
    }

    fun newVaultId(): String = Crypto.random(16).toHexString()

    /** Neuer Tresor: zufälliger MK, verpackt mit dem Master-Passwort. */
    fun create(password: String, kdf: Kdf, device: String, now: Long): Pair<KeySlots, VaultKeys> {
        val id = newVaultId()
        val mk = Crypto.random(32)
        val slots = wrap(id, mk, password, kdf, device, now)
        return slots to VaultKeys(id, mk)
    }

    fun wrap(vaultId: String, mk: ByteArray, password: String, kdf: Kdf, device: String, now: Long, recovery: String = ""): KeySlots {
        val salt = Crypto.random(32)
        val saltB = Crypto.b64(salt)
        val k = kek(password, kdf, salt)
        val w = Crypto.seal(k, mk, slotAad(vaultId, kdf, saltB))
        k.wipe()
        return KeySlots(vaultId, kdf, saltB, Crypto.b64(w), recovery, now, device)
    }

    /** Master-Passwort prüfen und MK auspacken. */
    fun unlock(slots: KeySlots, password: String): VaultKeys {
        if (!slots.kdf.acceptable()) throw VaultCorruptException("Unsichere Schlüsselparameter – Tresor abgelehnt")
        val k = kek(password, slots.kdf, Crypto.unb64(slots.salt))
        val mk = Crypto.open(k, Crypto.unb64(slots.wrapped), slotAad(slots.vaultId, slots.kdf, slots.salt))
        k.wipe()
        if (mk == null || mk.size != 32) throw WrongPasswordException()
        return VaultKeys(slots.vaultId, mk)
    }

    // ---------- Wiederherstellungsschlüssel ----------
    private fun recoveryKek(vaultId: String, rk: ByteArray) = Crypto.hkdf(rk, vaultId.encodeToByteArray(), "pocketkey recovery v1", 32)

    /** Erzeugt einen Wiederherstellungsschlüssel (Text zum Ausdrucken) und das passende Fach. */
    fun newRecovery(keys: VaultKeys): Pair<String, String> {
        val rk = Crypto.random(32)
        val mk = keys.master()
        val kek = recoveryKek(keys.vaultId, rk)
        val w = Crypto.seal(kek, mk, "pocketkey recovery slot v1|${keys.vaultId}".encodeToByteArray())
        mk.wipe(); kek.wipe()
        val code = Crypto.groupedCode(rk); rk.wipe()
        return code to Crypto.b64(w)
    }

    fun unlockRecovery(slots: KeySlots, code: String): VaultKeys {
        if (slots.recovery.isEmpty()) throw WrongPasswordException()
        val rk = Crypto.parseGroupedCode(code) ?: throw WrongPasswordException()
        val kek = recoveryKek(slots.vaultId, rk)
        val mk = Crypto.open(kek, Crypto.unb64(slots.recovery), "pocketkey recovery slot v1|${slots.vaultId}".encodeToByteArray())
        kek.wipe(); rk.wipe()
        if (mk == null || mk.size != 32) throw WrongPasswordException()
        return VaultKeys(slots.vaultId, mk)
    }

    // ---------- Einträge ----------
    private fun itemAad(id: String) = "pocketkey item v1|$id".encodeToByteArray()

    fun sealEntry(keys: VaultKeys, id: String, e: Entry): String {
        val plain = JsonCfg.encodeToString(e).encodeToByteArray()
        try { return Crypto.b64(Crypto.seal(keys.itemKey, plain, itemAad(id))) } finally { plain.wipe() }
    }

    fun openEntry(keys: VaultKeys, r: Record): Entry? {
        if (r.deleted || r.blob.isEmpty()) return null
        val plain = runCatching { Crypto.open(keys.itemKey, Crypto.unb64(r.blob), itemAad(r.id)) }.getOrNull() ?: return null
        try { return runCatching { JsonCfg.decodeFromString<Entry>(plain.decodeToString()) }.getOrNull() } finally { plain.wipe() }
    }

    // ---------- Datei ----------
    private fun dataAad(slotsJson: String) = concat("pocketkey data v1|".encodeToByteArray(), slotsJson.encodeToByteArray())

    fun encodeFile(keys: VaultKeys, slots: KeySlots, records: Collection<Record>): String {
        val slotsJson = JsonCfg.encodeToString(slots)
        val plain = JsonCfg.encodeToString(records.toList()).encodeToByteArray()
        val data = Crypto.seal(keys.fileKey, plain, dataAad(slotsJson))
        plain.wipe()
        return JsonCfg.encodeToString(VaultFileJson(slots = slotsJson, data = Crypto.b64(data)))
    }

    /** Nur die Schlüsselfächer lesen (vor dem Entsperren). */
    fun readSlots(text: String): Pair<VaultFileJson, KeySlots> {
        val f = runCatching { JsonCfg.decodeFromString<VaultFileJson>(text) }.getOrNull() ?: throw VaultCorruptException("Keine PocketKey-Tresordatei")
        if (f.format != VaultFileJson.FORMAT) throw VaultCorruptException("Keine PocketKey-Tresordatei")
        if (f.version > 1) throw VaultCorruptException("Tresor stammt von einer neueren PocketKey-Version – bitte aktualisieren")
        val s = runCatching { JsonCfg.decodeFromString<KeySlots>(f.slots) }.getOrNull() ?: throw VaultCorruptException("Schlüsselfach beschädigt")
        return f to s
    }

    fun decodeRecords(keys: VaultKeys, f: VaultFileJson): List<Record> {
        val plain = Crypto.open(keys.fileKey, Crypto.unb64(f.data), dataAad(f.slots))
            ?: throw VaultCorruptException("Tresordatei beschädigt oder manipuliert")
        try { return JsonCfg.decodeFromString(plain.decodeToString()) } finally { plain.wipe() }
    }
}
