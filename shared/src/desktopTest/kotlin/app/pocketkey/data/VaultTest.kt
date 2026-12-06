package app.pocketkey.data

import app.pocketkey.crypto.Crypto
import okio.Path.Companion.toPath
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VaultTest {
    private val fastKdf = Kdf(m = 64 * 1024, t = 2, p = 1)

    private class Fs { val root = kotlin.io.path.createTempDirectory("pk").toString() }
    private fun store(fs: Fs = Fs(), dir: String = "/a") = Store((fs.root + dir).toPath(), FileSystem.SYSTEM)
    private fun Fs.read(p: okio.Path, f: okio.BufferedSource.() -> String) = FileSystem.SYSTEM.read((root + p.toString()).toPath(), f)
    private fun Fs.write(p: okio.Path, f: okio.BufferedSink.() -> Unit) { FileSystem.SYSTEM.write((root + p.toString()).toPath()) { f() } }
    private fun Fs.delete(p: okio.Path) = FileSystem.SYSTEM.delete((root + p.toString()).toPath())

    @Test fun createLockUnlock() {
        val fs = Fs()
        val s = store(fs)
        s.create("korrekt pferd batterie", fastKdf)
        val id = s.save(null, Entry(title = "Bank", username = "anna", password = "S3hr-geheim!", totp = "JBSWY3DPEHPK3PXP"))
        assertEquals("Bank", s.overview().single().title)
        s.lock()
        assertFalse(s.isUnlocked)
        assertTrue(s.overview().isEmpty())
        assertNull(s.entry(id))
        assertFailsWith<WrongPasswordException> { s.unlock("falsch") }
        // Neu laden von der Platte
        val s2 = store(fs)
        s2.unlock("korrekt pferd batterie")
        assertEquals("S3hr-geheim!", s2.entry(id)!!.password)
        // Datei enthält keinen Klartext
        val raw = fs.read("/a/vault.pkv".toPath()) { readUtf8() }
        assertFalse(raw.contains("Bank") || raw.contains("anna") || raw.contains("geheim"))
    }

    @Test fun tamperingIsDetected() {
        val fs = Fs()
        val s = store(fs); s.create("pw-pw-pw-pw", fastKdf); s.save(null, Entry(title = "x"))
        s.save(null, Entry(title = "y"))   // erzeugt .bak
        val p = "/a/vault.pkv".toPath()
        val f = JsonCfg.decodeFromString<VaultFileJson>(fs.read(p) { readUtf8() })
        val data = Crypto.unb64(f.data); data[40] = (data[40].toInt() xor 1).toByte()
        fs.write(p) { writeUtf8(JsonCfg.encodeToString(VaultFileJson.serializer(), f.copy(data = Crypto.b64(data)))) }
        fs.delete("/a/vault.pkv.bak".toPath())
        assertFailsWith<VaultCorruptException> { store(fs).unlock("pw-pw-pw-pw") }
        // abgeschwächte KDF-Parameter werden abgelehnt
        val weak = f.copy(slots = f.slots.replace("\"m\":65536", "\"m\":1024"))
        fs.write(p) { writeUtf8(JsonCfg.encodeToString(VaultFileJson.serializer(), weak)) }
        assertFailsWith<VaultCorruptException> { store(fs).unlock("pw-pw-pw-pw") }
    }

    @Test fun passwordChangeAndRecovery() {
        val fs = Fs()
        val s = store(fs); s.create("alt-alt-alt", fastKdf)
        val id = s.save(null, Entry(title = "Mail", password = "a"))
        val code = s.createRecoveryCode()
        s.changePassword("neu-neu-neu", fastKdf)
        s.lock()
        assertFailsWith<WrongPasswordException> { s.unlock("alt-alt-alt") }
        s.unlock("neu-neu-neu"); s.lock()
        s.unlockRecovery(code.lowercase().replace("-", " "))
        assertEquals("Mail", s.entry(id)!!.title)
        assertFailsWith<WrongPasswordException> { s.lock(); s.unlockRecovery(Crypto.groupedCode(Crypto.random(32))) }
    }

    @Test fun historyTrashAndTombstones() {
        val s = store(); s.create("pw-pw-pw-pw", fastKdf)
        val id = s.save(null, Entry(title = "A", password = "eins"))
        s.save(id, s.entry(id)!!.copy(password = "zwei"))
        assertEquals("eins", s.entry(id)!!.history.single().password)
        s.trash(id); assertTrue(s.overview().single().trashed > 0)
        s.restore(id); assertEquals(0, s.overview().single().trashed)
        s.deleteForever(listOf(id)); assertTrue(s.overview().isEmpty())
        assertTrue(s.manifest().containsKey(id))
    }

    @Test fun syncMergeAndConflicts() {
        val fs = Fs()
        val a = store(fs, "/a"); a.create("gemeinsam-123", fastKdf)
        // Gerät B tritt bei: gleiche Schlüsselfächer
        val b = store(fs, "/b"); b.setPendingJoin(a.slots!!); assertTrue(b.isPendingJoin); b.unlock("gemeinsam-123")
        val id = a.save(null, Entry(title = "Konto", password = "1"))
        assertEquals(1, b.applyRemote(a.recordsFor(b.manifest())))
        assertEquals("1", b.entry(id)!!.password)
        // gleichzeitige Änderung -> Konfliktkopie auf beiden Seiten gleich
        a.save(id, a.entry(id)!!.copy(password = "A"))
        b.save(id, b.entry(id)!!.copy(password = "B"))
        val toB = a.recordsFor(b.manifest()); val toA = b.recordsFor(a.manifest())
        b.applyRemote(toB); a.applyRemote(toA)
        repeat(3) { b.applyRemote(a.recordsFor(b.manifest())); a.applyRemote(b.recordsFor(a.manifest())) }
        val pa = a.overview().map { a.entry(it.id)!!.password + "|" + it.title }.sorted()
        val pb = b.overview().map { b.entry(it.id)!!.password + "|" + it.title }.sorted()
        assertEquals(pa, pb)
        assertEquals(2, pa.size)
        assertTrue(pa.any { it.endsWith("(Konflikt)") })
        assertTrue(a.stateHash().contentEquals(b.stateHash()))
        // Löschung wird verteilt
        a.deleteForever(listOf(id)); b.applyRemote(a.recordsFor(b.manifest()))
        assertNull(b.entry(id))
        // fremder Tresor: Datensätze werden ignoriert
        val c = store(fs, "/c"); c.create("anderer", fastKdf); c.save(null, Entry(title = "fremd"))
        assertEquals(0, a.applyRemote(c.recordsFor(emptyMap())))
        // neueres Master-Passwort wird übernommen
        a.changePassword("neu-gemeinsam", fastKdf)
        assertTrue(b.applyRemoteSlots(a.slots!!)); b.lock(); b.unlock("neu-gemeinsam")
    }

    @Test fun generatorAndStrength() {
        val o = GenOptions(length = 24)
        repeat(200) {
            val p = Generator.password(o)
            assertEquals(24, p.length)
            assertTrue(p.any { it.isLowerCase() } && p.any { it.isUpperCase() } && p.any { it.isDigit() } && p.any { it in Generator.SYMBOLS })
            assertFalse(p.any { it in "Il1O0o" })
        }
        val pp = Generator.passphrase(GenOptions(passphrase = true, words = 6))
        assertEquals(6, pp.split('-').size)
        assertEquals(0, Strength.score("passwort123"))
        assertEquals(0, Strength.score("aaaaaaaa"))
        assertEquals(4, Strength.score(Generator.password(o)))
        assertTrue(Strength.score(pp) >= 4)
        assertTrue(Generator.entropy(o) > 140)
    }

    @Test fun totpRfc6238() {
        val t = Totp.parse("otpauth://totp/ACME%20Co:anna@example.com?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=ACME%20Co&digits=8")!!
        assertEquals("ACME Co", t.issuer); assertEquals("anna@example.com", t.account)
        assertEquals("94287082", t.code(59_000)); assertEquals("07081804", t.code(1111111109_000)); assertEquals("65353130", t.code(20000000000_000))
        assertEquals(6, Totp.parse("JBSWY3DPEHPK3PXP")!!.code(0).length)
        assertNull(Totp.parse("kein code!"))
    }

    @Test fun csvImportExport() {
        val bw = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n" +
            "Bank,1,login,Meine Bank,\"Zeile 1\nZeile 2\",,0,https://bank.ch,anna,\"pa,ss\"\"wort\",JBSWY3DPEHPK3PXP\n"
        val e = Csv.import(bw).single()
        assertEquals("Meine Bank", e.title); assertEquals("pa,ss\"wort", e.password); assertEquals("Zeile 1\nZeile 2", e.notes)
        assertEquals("Bank", e.folder); assertTrue(e.favorite); assertEquals("https://bank.ch", e.urls.single())
        val back = Csv.import(Csv.export(listOf(e))).single()
        assertEquals(e.password, back.password); assertEquals(e.title, back.title); assertEquals(e.totp, back.totp)
        val chrome = Csv.import("name,url,username,password\nGitHub,https://github.com/login,octo,x1\n").single()
        assertEquals("GitHub", chrome.title)
        assertNotNull(Csv.import("Title;Username;Password\nA;b;c\n").singleOrNull())
    }

    @Test fun rotateVaultKeyLocksOutOldKey() {
        val fs = Fs()
        val s = store(fs)
        s.create("korrekt pferd batterie", fastKdf)
        val id = s.save(null, Entry(title = "Bank", password = "alt-geheim-123"))
        val gone = s.save(null, Entry(title = "Weg"))
        s.trash(gone); s.deleteForever(listOf(gone))
        val oldMk = s.masterKeyForQuickUnlock()!!
        val oldVault = s.slots!!.vaultId
        assertFailsWith<WrongPasswordException> { s.rotateVaultKey("falsch") }
        s.rotateVaultKey("korrekt pferd batterie")
        assertTrue(s.slots!!.vaultId != oldVault)
        assertEquals("alt-geheim-123", s.entry(id)!!.password)
        assertEquals(1, s.manifest().size)   // Grabstein entfernt
        assertTrue(s.peers.isEmpty())
        // Alter Tresorschlüssel (z. B. von einem gestohlenen Gerät) öffnet die neue Datei nicht mehr
        val s2 = store(fs)
        assertFailsWith<Exception> { s2.unlockWithMaster(oldMk) }
        s2.unlock("korrekt pferd batterie")
        assertEquals("Bank", s2.entry(id)!!.title)
    }
}
