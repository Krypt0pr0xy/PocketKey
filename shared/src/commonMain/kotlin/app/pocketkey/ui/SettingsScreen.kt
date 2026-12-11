package app.pocketkey.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.pocketkey.AppState
import app.pocketkey.LocalSnackbar
import app.pocketkey.UpdateCheck
import app.pocketkey.crypto.engine
import app.pocketkey.data.Csv
import app.pocketkey.data.Kdf
import app.pocketkey.data.Strength
import app.pocketkey.data.ThemeMode
import app.pocketkey.data.ThemeStyle
import app.pocketkey.data.VaultCrypto
import app.pocketkey.data.WrongPasswordException
import app.pocketkey.platform.LocalServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(a: AppState, bottomBar: @Composable () -> Unit) {
    val st = a.settings
    val svc = LocalServices.current
    val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf(false) }
    var changePw by remember { mutableStateOf(false) }
    var rotate by remember { mutableStateOf(false) }
    var recoveryCode by remember { mutableStateOf<String?>(null) }
    var confirmRecovery by remember { mutableStateOf(false) }
    var confirmExport by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = { TopAppBar(colors = appBarColors(), title = { Text("Einstellungen", maxLines = 1) }) },
        bottomBar = bottomBar,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Header("Design", Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in ThemeStyle.entries) FilterChip(st.style == t, { a.updateSettings(st.copy(style = t)) }, label = { Text(t.label, maxLines = 1) })
                }
                Header("Darstellung", Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in ThemeMode.entries) FilterChip(st.theme == t, { a.updateSettings(st.copy(theme = t)) }, label = { Text(t.label, maxLines = 1) })
                }
                Header("Schriftgrösse", Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((s, l) in listOf(0.9f to "Klein", 1f to "Normal", 1.15f to "Gross", 1.3f to "Sehr gross")) FilterChip(st.textScale == s, { a.updateSettings(st.copy(textScale = s)) }, label = { Text(l, maxLines = 1) })
                }

                Header("Sperren", Modifier.padding(top = 8.dp))
                Text("Automatisch sperren nach", style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((s, l) in listOf(60 to "1 Min.", 300 to "5 Min.", 900 to "15 Min.", 3600 to "1 Std.", 0 to "Nie"))
                        FilterChip(st.lockAfterSec == s, { a.updateSettings(st.copy(lockAfterSec = s)) }, label = { Text(l) })
                }
                Toggle(if (svc.platform in setOf("Android", "iOS")) "Sperren, wenn die App verlassen wird" else "Sperren beim Minimieren", "Empfohlen", st.lockOnBackground) { a.updateSettings(st.copy(lockOnBackground = it)) }
                if (svc.canBiometric) Toggle("Mit Fingerabdruck / Gesicht entsperren", "Der Tresorschlüssel liegt dann zusätzlich im Hardware-Schlüsselspeicher dieses Geräts. Das Master-Passwort bleibt nötig nach Neustart der App-Daten oder neuen Fingerabdrücken.", st.biometric && svc.biometricEnrolled()) { on ->
                    if (on) scope.launch { if (!a.enableBiometric()) a.message = "Nicht aktiviert" } else a.disableBiometric()
                }
                Text("Zwischenablage leeren nach", style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((s, l) in listOf(15 to "15 s", 30 to "30 s", 60 to "1 Min.", 0 to "Nie")) FilterChip(st.clipboardClearSec == s, { a.updateSettings(st.copy(clipboardClearSec = s)) }, label = { Text(l) })
                }
                if (svc.platform == "Android") Toggle("Bildschirmfotos verhindern", "Auch keine Vorschau in den zuletzt verwendeten Apps", st.blockScreenshots) { a.updateSettings(st.copy(blockScreenshots = it)) }

                Header("Master-Passwort & Wiederherstellung", Modifier.padding(top = 8.dp))
                val slots = a.store.slots
                if (slots != null) Hint("Schlüsselableitung: Argon2id, ${slots.kdf.m / 1024} MiB, ${slots.kdf.t} Durchläufe, ${slots.kdf.p} Threads · zuletzt geändert ${fmtTime(slots.changed)}" + if (slots.changedBy.isNotBlank()) " auf ${slots.changedBy}" else "")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { changePw = true }) { Text("Master-Passwort ändern") }
                    TextButton(onClick = { rotate = true }) { Text("Tresorschlüssel erneuern") }
                }
                Hint("Gerät verloren oder gestohlen? Tresorschlüssel erneuern: Alles wird neu verschlüsselt, alte Geräte und alte Sicherungen werden ausgesperrt. Deine anderen Geräte koppelst du danach neu.")
                Hint(if (slots?.recovery?.isNotEmpty() == true) "Ein Wiederherstellungsschlüssel ist eingerichtet. Damit kommst du an den Tresor, wenn du das Master-Passwort vergisst – bewahre ihn offline auf (ausgedruckt, Tresor)." else "Kein Wiederherstellungsschlüssel. Ohne Master-Passwort ist der Tresor dann verloren – niemand kann ihn zurücksetzen.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { confirmRecovery = true }) { Text(if (slots?.recovery?.isNotEmpty() == true) "Neuen Schlüssel erzeugen" else "Wiederherstellungsschlüssel erzeugen") }
                    if (slots?.recovery?.isNotEmpty() == true) TextButton(onClick = { a.store.removeRecoveryCode(); a.refresh(); a.message = "Wiederherstellungsschlüssel entfernt" }) { Text("Entfernen") }
                }

                Header("Import / Export", Modifier.padding(top = 8.dp))
                Hint("Import aus KeePass/KeePassXC, Bitwarden, 1Password, Proton Pass, Chrome/Edge oder Firefox (CSV-Export). Danach die CSV-Datei sicher löschen!")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            a.externalActivity = true
                            val txt = try { svc.openTextFile() } finally { a.externalActivity = false } ?: return@launch
                            a.message = runCatching { val list = withContext(Dispatchers.IO) { Csv.import(txt) }; "${a.store.importAll(list)} Einträge importiert" }
                                .getOrElse { "Import fehlgeschlagen: ${it.message}" }
                        }
                    }) { Text("CSV importieren …") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val bytes = withContext(Dispatchers.IO) { a.store.dir.let { okio.FileSystem.SYSTEM.read(it / "vault.pkv") { readByteArray() } } }
                            a.externalActivity = true
                            val ok = try { svc.saveFile("PocketKey-Sicherung.pkv", bytes) } finally { a.externalActivity = false }
                            if (ok) a.message = "Verschlüsselte Sicherung gespeichert"
                        }
                    }) { Text("Sicherung speichern …") }
                }
                TextButton(onClick = { confirmExport = true }) { Text("Als CSV exportieren (unverschlüsselt) …", color = MaterialTheme.colorScheme.error) }

                if (svc.canBrowserAddon) {
                    Header("Browser-Addon", Modifier.padding(top = 8.dp))
                    Toggle("Browser-Addon erlauben", "Brave, Chrome, Edge: Logins auf Webseiten ausfüllen. Nur bei entsperrtem Tresor, nur auf Klick und nur für passende Adressen. Jedes Addon muss hier einmal bestätigt werden.", st.browserAddon) { on ->
                        val e = svc.setBrowserAddon(on)
                        if (e == null) a.updateSettings(st.copy(browserAddon = on)) else a.message = e
                    }
                    val n = remember(a.rev, st.browserAddon) { svc.browserClientCount() }
                    if (n > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint("$n Addon${if (n == 1) "" else "s"} verbunden", Modifier.weight(1f))
                        TextButton(onClick = { svc.removeBrowserClients(); a.refresh(); a.message = "Alle Addons getrennt" }) { Text("Alle trennen") }
                    }
                    TextButton(onClick = { svc.openUrl("https://github.com/Krypt0pr0xy/PocketKey#browser-addon") }) { Text("Addon installieren …") }
                }

                Header("Gerät", Modifier.padding(top = 8.dp))
                Text(a.device.name, style = MaterialTheme.typography.bodyLarge)
                Hint("So erscheint dieses Gerät auf deinen anderen Geräten.")
                TextButton(onClick = { rename = true }) { Text("Umbenennen") }

                Header("App", Modifier.padding(top = 8.dp))
                Text("PocketKey ${svc.versionName} · ${svc.platform}", style = MaterialTheme.typography.bodyLarge)
                if (svc.platform != "iOS") {
                    Toggle("Automatisch aktualisieren", if (svc.platform == "Android") "Beim Start nach neuen Versionen suchen" else "Neue Versionen im Hintergrund laden", st.autoUpdate) { a.updateSettings(st.copy(autoUpdate = it)) }
                    UpdateCheck(auto = false)
                }
                Hint("Kryptografie: ${engine.name} · Argon2id · XChaCha20-Poly1305 · X25519 + ML-KEM-768 (FIPS 203) · Updates mit Ed25519 signiert")
                TextButton(onClick = { confirmDelete = true }) { Text("Tresor von diesem Gerät entfernen …", color = MaterialTheme.colorScheme.error) }
                Hint(
                    "PocketKey speichert alles nur auf deinen Geräten und gleicht im lokalen Netzwerk Ende-zu-Ende-verschlüsselt ab. Kein Server, kein Konto, keine Telemetrie.",
                    Modifier.padding(top = 8.dp, bottom = 24.dp),
                )
            }
        }
    }
    if (rename) TextDialog("Gerät umbenennen", a.device.name, onDismiss = { rename = false }) { a.renameDevice(it) }
    if (changePw) ChangePasswordDialog(a) { changePw = false }
    if (rotate) RotateKeyDialog(a) { rotate = false }
    if (confirmRecovery) ConfirmDialog("Wiederherstellungsschlüssel erzeugen?", "Ein bisheriger Schlüssel wird ungültig. Der neue wird nur einmal angezeigt.", "Erzeugen", { confirmRecovery = false }) {
        recoveryCode = a.store.createRecoveryCode(); a.refresh()
    }
    recoveryCode?.let { code ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Wiederherstellungsschlüssel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Schreib ihn auf oder drucke ihn aus und bewahre ihn sicher und offline auf. Wer ihn hat, kann deinen Tresor öffnen.")
                    SelectionContainer { Text(code.chunked(20).joinToString("\n"), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
                }
            },
            confirmButton = { Button(onClick = { recoveryCode = null }) { Text("Ich habe ihn aufgeschrieben") } },
        )
    }
    if (confirmExport) ConfirmDialog(
        "Unverschlüsselt exportieren?", "Die CSV-Datei enthält alle Passwörter im Klartext. Jeder mit Zugriff auf die Datei kann sie lesen. Nach der Verwendung sicher löschen.", "Exportieren", { confirmExport = false },
    ) {
        scope.launch {
            val csv = withContext(Dispatchers.IO) { Csv.export(a.overview().filter { it.trashed == 0L }.mapNotNull { a.entry(it.id) }) }
            a.externalActivity = true
            val ok = try { svc.saveFile("PocketKey-Export.csv", csv.encodeToByteArray()) } finally { a.externalActivity = false }
            if (ok) a.message = "Exportiert – Datei nach Gebrauch löschen!"
        }
    }
    if (confirmDelete) ConfirmDialog("Tresor von diesem Gerät entfernen?", "Alle Einträge werden von DIESEM Gerät gelöscht. Andere gekoppelte Geräte behalten den Tresor. Ohne andere Geräte oder Sicherung sind die Daten verloren.", "Entfernen", { confirmDelete = false }) {
        a.lock(); a.store.deleteLocalVault(); svc.biometricClear(); a.refresh()
    }
}

@Composable
private fun ChangePasswordDialog(a: AppState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var kdf by remember { mutableStateOf(a.store.slots?.kdf ?: Kdf.STANDARD) }
    var err by remember { mutableStateOf<String?>(null) }
    val score = if (pw.isEmpty()) -1 else Strength.score(pw)
    AlertDialog(
        onDismissRequest = { if (!a.busy) onDismiss() },
        title = { Text("Master-Passwort ändern") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(old, { old = it; err = null }, "Bisheriges Master-Passwort", Modifier.fillMaxWidth(), mono = false)
                PasswordField(pw, { pw = it }, "Neues Master-Passwort", Modifier.fillMaxWidth(), mono = false)
                StrengthBar(score, if (score >= 0) Strength.labels[score] else null)
                PasswordField(pw2, { pw2 = it }, "Wiederholen", Modifier.fillMaxWidth(), isError = pw2.isNotEmpty() && pw != pw2, mono = false)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((k, l) in listOf(Kdf.STANDARD to "Standard", Kdf.HIGH to "Hoch", Kdf.VERY_HIGH to "Sehr hoch")) FilterChip(kdf == k, { kdf = k }, label = { Text(l) })
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (a.busy) Hint("Schlüssel werden abgeleitet …")
            }
        },
        confirmButton = {
            Button(enabled = !a.busy && pw.length >= 10 && score >= 2 && pw == pw2 && old.isNotEmpty(), onClick = {
                scope.launch {
                    // Bisheriges Passwort prüfen, bevor gewechselt wird
                    val s = a.store.slots ?: return@launch
                    val okOld = withContext(Dispatchers.IO) { runCatching { VaultCrypto.unlock(s, old).wipe(); true }.getOrElse { it !is WrongPasswordException } }
                    if (!okOld) { err = "Bisheriges Passwort falsch"; return@launch }
                    a.changePassword(pw, kdf); onDismiss()
                }
            }) { Text("Ändern") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !a.busy) { Text("Abbrechen") } },
    )
}

@Composable
private fun RotateKeyDialog(a: AppState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!a.busy) onDismiss() },
        title = { Text("Tresorschlüssel erneuern?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ein neuer Tresorschlüssel wird erzeugt und alle Einträge werden neu verschlüsselt. Danach gilt:")
                Hint("• Gekoppelte Geräte, alte Sicherungen und der Wiederherstellungsschlüssel werden ungültig.\n• Fingerabdruck/Face ID muss neu eingerichtet werden.\n• Andere eigene Geräte: dort Tresor entfernen und neu koppeln.\n• Papierkorb wird geleert.")
                PasswordField(pw, { pw = it; err = null }, "Master-Passwort zur Bestätigung", Modifier.fillMaxWidth(), mono = false)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (a.busy) Hint("Wird neu verschlüsselt …")
            }
        },
        confirmButton = {
            Button(enabled = !a.busy && pw.isNotEmpty(), onClick = {
                scope.launch {
                    try { a.rotateVaultKey(pw); onDismiss() }
                    catch (_: WrongPasswordException) { err = "Passwort falsch" }
                    catch (e: Exception) { err = e.message ?: "Fehler" }
                }
            }) { Text("Erneuern") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !a.busy) { Text("Abbrechen") } },
    )
}
