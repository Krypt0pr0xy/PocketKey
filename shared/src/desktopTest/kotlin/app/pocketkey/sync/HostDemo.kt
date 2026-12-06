package app.pocketkey.sync

import app.pocketkey.data.Entry
import app.pocketkey.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.Path.Companion.toPath
import java.io.File
import kotlin.test.Test

/**
 * Nur mit PK_HOST_DIR (CI): PC-Seite für den Handy↔PC-Test. Legt einen Tresor mit Eintrag an, zeigt einen
 * Kopplungscode (Datei "pair"), wartet, bis vom Handy der Eintrag "Vom Handy" ankommt (Datei "got").
 */
class HostDemo {
    @Test fun host() {
        val root = System.getenv("PK_HOST_DIR") ?: return
        val dir = File(root).apply { mkdirs() }
        val s = Store(File(dir, "vault").apply { mkdirs() }.path.toPath())
        s.create("korrekt-pferd-batterie-42"); s.renameDevice("CI-PC")
        s.save(null, Entry(title = "Vom PC", username = "anna", password = "PC-geheim-77"))
        val sync = SyncService(s, CoroutineScope(SupervisorJob() + Dispatchers.Default), "Linux"); sync.start()
        val code = sync.startPairing()
        File(dir, "pair.tmp").writeText("$code ${sync.status.value.tcpPort}\n"); File(dir, "pair.tmp").renameTo(File(dir, "pair"))
        println("Kopplungscode $code Port ${sync.status.value.tcpPort}")
        val end = System.currentTimeMillis() + 25 * 60_000
        while (System.currentTimeMillis() < end) {
            if (s.overview().any { it.title == "Vom Handy" }) { File(dir, "got").writeText("ok\n"); println("Eintrag vom Handy empfangen"); break }
            if (sync.status.value.pairingCode == null && s.peers.isNotEmpty()) sync.syncNow()
            Thread.sleep(2000)
        }
        Thread.sleep(5000); sync.stop()
    }
}
