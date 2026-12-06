package app.pocketkey.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pocketkey.AppState
import app.pocketkey.LocalSnackbar
import app.pocketkey.net.Net
import app.pocketkey.platform.LocalServices
import app.pocketkey.platform.nowMillis
import app.pocketkey.sync.PairQr
import app.pocketkey.ui.icons.Devices
import app.pocketkey.ui.icons.QrCode2
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(a: AppState, bottomBar: @Composable () -> Unit) {
    val st by a.sync.status.collectAsState()
    val cs = MaterialTheme.colorScheme
    val svc = LocalServices.current
    var now by remember { mutableLongStateOf(nowMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = nowMillis() } }
    var addAddr by remember { mutableStateOf(false) }
    var removePeer by remember { mutableStateOf<String?>(null) }
    @Suppress("UNUSED_VARIABLE") val rev = a.rev

    Scaffold(
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(colors = appBarColors(), title = { Text("Sync", maxLines = 1) }, actions = {
                if (a.settings.syncEnabled) IconButton(onClick = { a.sync.syncNow(); a.message = "Abgleich gestartet" }) { Icon(Icons.Rounded.Refresh, "Jetzt abgleichen") }
            })
        },
        bottomBar = bottomBar,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer), border = cardBorder(), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, tint = cs.primary); Spacer(Modifier.width(8.dp))
                            Text("Mein Tresor", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        val online = st.online.size
                        Text(
                            when {
                                !a.settings.syncEnabled -> "Sync ist ausgeschaltet"
                                !st.running -> "Sync startet …"
                                st.syncing.isNotEmpty() -> "Gleiche ab …"
                                online == 0 -> "Kein anderes eigenes Gerät im Netzwerk gefunden"
                                else -> "$online eigene${if (online == 1) "s Gerät" else " Geräte"} online"
                            }, style = MaterialTheme.typography.bodyLarge,
                        )
                        if (st.lastSyncAt > 0) Hint("Letzter Abgleich ${fmtTime(st.lastSyncAt)}" + if (st.lastReceived > 0) " · ${st.lastReceived} Änderungen empfangen" else "")
                        st.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.error) }
                        Hint("Dieses Gerät: ${a.device.name} · ${Net.localAddresses().joinToString(", ").ifEmpty { "kein Netzwerk" }}" + if (st.tcpPort > 0) " · Port ${st.tcpPort}" else "")
                    }
                }
                Toggle("Automatisch synchronisieren", "Im gleichen Netzwerk (WLAN/LAN), nur mit deinen eigenen Geräten, solange der Tresor entsperrt ist", a.settings.syncEnabled) {
                    a.updateSettings(a.settings.copy(syncEnabled = it))
                }

                Header("Gerät hinzufügen", Modifier.padding(top = 8.dp))
                val code = st.pairingCode
                if (code != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = cs.secondaryContainer), shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            val qr = remember(code, st.tcpPort) { svc.qrMatrix(PairQr.encode(code, st.tcpPort, Net.localAddresses(), a.device.name)) }
                            if (qr != null) {
                                Text("Mit dem neuen Gerät scannen", style = MaterialTheme.typography.labelLarge)
                                QrCode(qr, 220.dp, Modifier.padding(vertical = 10.dp))
                                Text("oder Code eingeben", style = MaterialTheme.typography.labelLarge)
                            } else Text("Auf dem neuen Gerät eingeben", style = MaterialTheme.typography.labelLarge)
                            SelectionContainer {
                                Text(code.chunked(15).joinToString("\n"), fontSize = 24.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = cs.primary)
                            }
                            val left = ((st.pairingExpires - now) / 1000).coerceAtLeast(0)
                            Hint("Adresse: ${Net.localAddresses().firstOrNull() ?: "?"}:${st.tcpPort} · noch ${left / 60}:${(left % 60).toString().padStart(2, '0')}", Modifier.padding(top = 6.dp))
                            TextButton(onClick = { a.sync.stopPairing() }) { Text("Abbrechen") }
                        }
                    }
                } else {
                    Hint("Auf dem neuen Gerät PocketKey installieren → „Mit Tresor auf anderem Gerät verbinden“. Übertragen wird nur der mit deinem Master-Passwort verschlüsselte Tresorschlüssel; der Code (120 Bit) geht nie über das Netz.")
                    Button(onClick = { if (!a.settings.syncEnabled) a.updateSettings(a.settings.copy(syncEnabled = true)); a.sync.startPairing() }) {
                        Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Kopplungscode anzeigen")
                    }
                }

                Header("Meine Geräte", Modifier.padding(top = 8.dp))
                val peers = a.store.peers.values.sortedByDescending { it.lastSync }
                if (peers.isEmpty()) Hint("Noch keine anderen Geräte gekoppelt.")
                for (p in peers) {
                    val on = (st.online[p.id] ?: 0) > now - 15_000
                    Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer), border = cardBorder(), shape = MaterialTheme.shapes.medium) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Devices, null, tint = cs.onSurfaceVariant); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.name.ifBlank { "Gerät" }, fontWeight = FontWeight.SemiBold)
                                    if (on) { Spacer(Modifier.width(8.dp)); Dot(Color(0xFF2EA66F), 8) }
                                }
                                Hint(listOf(p.platform, if (p.lastSync > 0) "Abgleich ${fmtTime(p.lastSync)}" else "noch kein Abgleich", p.address).filter { it.isNotBlank() }.joinToString(" · "))
                            }
                            IconButton(onClick = { removePeer = p.id }) { Icon(Icons.Rounded.Delete, "Entfernen", tint = cs.onSurfaceVariant) }
                        }
                    }
                }

                Header("Feste Adressen", Modifier.padding(top = 8.dp))
                Hint("Falls sich Geräte nicht finden (Gäste-WLAN, getrennte Netze, VPN wie Tailscale): Adresse des anderen Geräts eintragen.")
                for (m in a.settings.manualPeers) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m, Modifier.weight(1f), fontFamily = FontFamily.Monospace)
                    IconButton(onClick = { a.updateSettings(a.settings.copy(manualPeers = a.settings.manualPeers - m)) }) { Icon(Icons.Rounded.Delete, "Entfernen") }
                }
                OutlinedButton(onClick = { addAddr = true }) { Text("Adresse hinzufügen") }

                Header("Sicherheit", Modifier.padding(top = 8.dp))
                Hint(
                    "Geräte erkennen sich über verschlüsselte Ankündigungen und verbinden sich mit einem hybriden Schlüsselaustausch " +
                        "(X25519 + ML-KEM-768, post-quanten-sicher). Beide Seiten beweisen, dass sie den Tresorschlüssel kennen. " +
                        "Die Einträge bleiben zusätzlich Ende-zu-Ende verschlüsselt. Kein Server, kein Konto, kein Internet nötig.",
                    Modifier.padding(bottom = 24.dp),
                )
            }
        }
    }
    if (addAddr) TextDialog("Feste Adresse", label = "IP oder Name, optional :Port", onDismiss = { addAddr = false }) { t ->
        val v = t.trim()
        if (v.isNotEmpty() && v.length < 100 && v !in a.settings.manualPeers) a.updateSettings(a.settings.copy(manualPeers = a.settings.manualPeers + v))
    }
    removePeer?.let { id ->
        ConfirmDialog("Gerät entfernen?", "Es wird aus der Liste entfernt. Achtung: Es kennt den Tresorschlüssel weiterhin. Bei Verlust eines Geräts: Master-Passwort ändern.", "Entfernen", { removePeer = null }) {
            a.store.removePeer(id); a.refresh()
        }
    }
}
