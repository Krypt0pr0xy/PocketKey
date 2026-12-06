package app.pocketkey.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.pocketkey.AppState
import app.pocketkey.data.Kdf
import app.pocketkey.data.Strength
import app.pocketkey.platform.LocalServices
import app.pocketkey.sync.PairQr
import app.pocketkey.sync.Pairing
import app.pocketkey.ui.icons.Fingerprint
import app.pocketkey.ui.icons.QrCodeScanner
import app.pocketkey.ui.icons.Shield
import kotlinx.coroutines.launch

/** Rahmen für Sperr- und Einrichtungsbildschirme: mittig, schmal, mit Logo. */
@Composable
private fun Frame(subtitle: String, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Shield, null, Modifier.size(64.dp), tint = cs.primary)
            }
            Text("PocketKey", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Hint(subtitle, Modifier.padding(bottom = 8.dp))
            content()
        }
    }
}

@Composable
fun LockScreen(a: AppState) {
    val scope = rememberCoroutineScope()
    val svc = LocalServices.current
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var recovery by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val canBio = a.settings.biometric && svc.canBiometric && svc.biometricEnrolled() && !a.pendingJoin
    fun go() {
        if (pw.isEmpty() || a.busy) return
        scope.launch {
            err = if (recovery) a.unlockRecovery(pw) else a.unlock(pw)
            if (err == null) pw = "" // Feld leeren
        }
    }
    LaunchedEffect(Unit) {
        if (canBio) { err = a.unlockBiometric().takeIf { it != "Abgebrochen" } }
        runCatching { focus.requestFocus() }
    }
    Frame(if (a.pendingJoin) "Gekoppelt. Gib das Master-Passwort deines Tresors ein, um die Einträge zu laden." else "Tresor gesperrt") {
        if (recovery) {
            OutlinedTextField(
                pw, { pw = it; err = null }, label = { Text("Wiederherstellungsschlüssel") }, isError = err != null,
                modifier = Modifier.fillMaxWidth().focusRequester(focus), minLines = 2,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
        } else {
            PasswordField(pw, { pw = it; err = null }, "Master-Passwort", Modifier.fillMaxWidth().focusRequester(focus), imeAction = ImeAction.Go, onDone = ::go, isError = err != null, mono = false)
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(onClick = ::go, enabled = !a.busy && pw.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
            if (a.busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Schlüssel wird abgeleitet …") }
            else Text("Entsperren")
        }
        if (canBio) OutlinedButton(onClick = { scope.launch { err = a.unlockBiometric().takeIf { it != "Abgebrochen" } } }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Fingerprint, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Mit Fingerabdruck / Gesicht")
        }
        if (!a.pendingJoin) TextButton(onClick = { recovery = !recovery; pw = ""; err = null }) {
            Text(if (recovery) "Master-Passwort verwenden" else "Passwort vergessen? Wiederherstellungsschlüssel verwenden")
        } else TextButton(onClick = { a.store.cancelPendingJoin(); a.refresh() }) { Text("Kopplung abbrechen") }
        Hint("Argon2id · XChaCha20-Poly1305 · ML-KEM-768", Modifier.padding(top = 12.dp))
    }
}

private enum class SetupStep { WELCOME, CREATE, JOIN }

@Composable
fun SetupScreen(a: AppState) {
    var step by remember { mutableStateOf(SetupStep.WELCOME) }
    when (step) {
        SetupStep.WELCOME -> Frame("Passwort-Manager ohne Cloud. Deine Passwörter liegen nur verschlüsselt auf deinen Geräten.") {
            Button(onClick = { step = SetupStep.CREATE }, Modifier.fillMaxWidth().height(48.dp)) { Text("Neuen Tresor anlegen") }
            OutlinedButton(onClick = { step = SetupStep.JOIN }, Modifier.fillMaxWidth().height(48.dp)) { Text("Mit Tresor auf anderem Gerät verbinden") }
            Hint("Verbinden: auf dem anderen Gerät Sync → Gerät hinzufügen.", Modifier.padding(top = 4.dp))
        }
        SetupStep.CREATE -> CreateVault(a) { step = SetupStep.WELCOME }
        SetupStep.JOIN -> JoinVault(a) { step = SetupStep.WELCOME }
    }
}

@Composable
private fun CreateVault(a: AppState, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var kdf by remember { mutableStateOf(Kdf.STANDARD) }
    val bits = Strength.bits(pw)
    val score = if (pw.isEmpty()) -1 else Strength.score(pw)
    val ok = pw.length >= 10 && score >= 2 && pw == pw2
    Frame("Wähle ein Master-Passwort. Es ist der einzige Schlüssel zu deinem Tresor – niemand kann es zurücksetzen.") {
        PasswordField(pw, { pw = it }, "Master-Passwort", Modifier.fillMaxWidth(), imeAction = ImeAction.Next, mono = false)
        StrengthBar(score, if (pw.isEmpty()) "Tipp: eine Passphrase aus 5–6 zufälligen Wörtern ist stark und gut merkbar." else "${Strength.labels[score.coerceAtLeast(0)]} · ca. ${bits.toInt()} Bit", Modifier.fillMaxWidth())
        PasswordField(pw2, { pw2 = it }, "Wiederholen", Modifier.fillMaxWidth(), isError = pw2.isNotEmpty() && pw2 != pw, mono = false)
        if (pw.isNotEmpty() && pw.length < 10) Hint("Mindestens 10 Zeichen", color = MaterialTheme.colorScheme.error)
        Header("Schutzstufe", Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for ((k, l) in listOf(Kdf.STANDARD to "Standard", Kdf.HIGH to "Hoch", Kdf.VERY_HIGH to "Sehr hoch"))
                FilterChip(kdf == k, { kdf = k }, label = { Text(l) })
        }
        Hint("Argon2id mit ${kdf.m / 1024} MiB Speicher und ${kdf.t} Durchläufen: jeder Rateversuch kostet einen Angreifer so viel Speicher und Zeit. Höher = langsameres Entsperren.", Modifier.fillMaxWidth())
        Button(onClick = { scope.launch { a.create(pw, kdf); pw = ""; pw2 = "" } }, enabled = ok && !a.busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            if (a.busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Tresor wird angelegt …") } else Text("Tresor anlegen")
        }
        TextButton(onClick = back) { Text("Zurück") }
    }
}

@Composable
private fun JoinVault(a: AppState, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val svc = LocalServices.current
    val st by a.sync.status.collectAsState()
    var code by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    fun join(hosts: List<String>, port: Int, c: String) {
        if (Pairing.normalize(c) == null) { err = "Code unvollständig (24 Zeichen)"; return }
        working = true; err = null
        scope.launch {
            err = runCatching { a.sync.join(hosts, port, c); a.refresh() }.exceptionOrNull()?.let { it.message ?: "Verbindung fehlgeschlagen" }
            working = false
        }
    }
    Frame("Auf dem anderen Gerät: Sync → Gerät hinzufügen. Dort erscheinen QR-Code und Kopplungscode.") {
        if (svc.canScanQr) Button(enabled = !working, onClick = {
            scope.launch {
                a.externalActivity = true
                val txt = try { svc.scanQr() } finally { a.externalActivity = false }
                val info = txt?.let { PairQr.decode(it) }
                if (txt != null && info == null) err = "Kein PocketKey-Kopplungscode"
                if (info != null) join(info.hosts, info.port, info.code)
            }
        }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("QR-Code scannen")
        }
        OutlinedTextField(
            code, { code = it.uppercase(); err = null }, label = { Text("Kopplungscode") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            placeholder = { Text("XXXX-XXXX-XXXX-XXXX-XXXX-XXXX") },
        )
        val offers = st.offers
        if (offers.isNotEmpty()) {
            Header("Gefundene Geräte", Modifier.fillMaxWidth())
            for (o in offers) Card(
                Modifier.fillMaxWidth().clickable(enabled = !working) { join(listOf(o.host), o.port, code) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), border = cardBorder(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(o.name.ifBlank { "Gerät" }, fontWeight = FontWeight.SemiBold)
                    Hint("${o.host} · antippen, nachdem der Code eingegeben ist")
                }
            }
        } else Hint("Suche Geräte im Netzwerk … Falls keines erscheint: Adresse eingeben.", Modifier.fillMaxWidth(), )
        OutlinedTextField(host, { host = it.trim() }, label = { Text("Adresse (optional), z. B. 192.168.1.20") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (host.isNotEmpty()) Button(onClick = {
            val (h, p) = app.pocketkey.sync.SyncService.splitHost(host); join(listOf(h), p, code)
        }, enabled = !working, modifier = Modifier.fillMaxWidth()) { Text("Verbinden") }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        if (working) CircularProgressIndicator()
        Hint("Der Code geht nie über das Netz. Übertragen wird nur der mit deinem Master-Passwort verschlüsselte Tresorschlüssel (X25519 + ML-KEM-768).", Modifier.fillMaxWidth())
        TextButton(onClick = back) { Text("Zurück") }
    }
}
