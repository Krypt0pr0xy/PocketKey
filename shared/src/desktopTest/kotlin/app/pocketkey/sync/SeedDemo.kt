package app.pocketkey.sync

import app.pocketkey.data.Entry
import app.pocketkey.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import kotlin.test.Test

/** Nur mit PK_SEED_DIR: legt zwei gekoppelte Datenordner A (mit Einträgen) und B (leer) für einen End-to-End-Test der PC-App an. */
class SeedDemo {
    @Test fun seed() {
        val root = System.getenv("PK_SEED_DIR") ?: return
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val a = Store("$root/A".toPath().also { java.io.File(it.toString()).mkdirs() })
            a.create("korrekt-pferd-batterie-42")
            a.renameDevice("PC-A")
            a.save(null, Entry(title = "PostFinance", username = "anna", password = "Fenster-Wolke-Tiger-42", totp = "JBSWY3DPEHPK3PXP"))
            a.save(null, Entry(title = "GitHub", username = "amuster", password = "Vq7#kP2!mZx9@Lr4"))
            val sa = SyncService(a, scope, "Linux"); sa.start()
            val code = sa.startPairing()
            val b = Store("$root/B".toPath().also { java.io.File(it.toString()).mkdirs() })
            b.renameDevice("PC-B")
            SyncService(b, scope, "Linux").join(listOf("127.0.0.1"), sa.status.value.tcpPort, code)
            b.unlock("korrekt-pferd-batterie-42")
            println("B Einträge nach Kopplung: " + b.overview().size)
            b.lock(); a.lock(); sa.stop()
        }
    }
}
