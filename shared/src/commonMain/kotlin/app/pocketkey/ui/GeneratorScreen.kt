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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pocketkey.AppState
import app.pocketkey.LocalSnackbar
import app.pocketkey.data.GenOptions
import app.pocketkey.data.Generator
import app.pocketkey.data.Strength
import app.pocketkey.ui.icons.ContentCopy
import kotlin.math.roundToInt

/** Einstellungen + Vorschau des Generators (auch im Dialog beim Bearbeiten verwendet). */
@Composable
fun GeneratorControls(o: GenOptions, pw: String, onOptions: (GenOptions) -> Unit, regenerate: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bits = Generator.entropy(o)
    val score = when { bits < 40 -> 1; bits < 60 -> 2; bits < 80 -> 3; else -> 4 }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SelectionContainer(Modifier.weight(1f)) { Text(pw, fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
                IconButton(onClick = regenerate) { Icon(Icons.Rounded.Refresh, "Neu erzeugen") }
            }
        }
        StrengthBar(score, "${Strength.labels[score]} · ${bits.roundToInt()} Bit Zufall · knacken: ${Strength.crackTime(bits)}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!o.passphrase, { onOptions(o.copy(passphrase = false)) }, label = { Text("Passwort") })
            FilterChip(o.passphrase, { onOptions(o.copy(passphrase = true)) }, label = { Text("Passphrase") })
        }
        if (!o.passphrase) {
            Text("Länge: ${o.length}", style = MaterialTheme.typography.bodyLarge)
            Slider(o.length.toFloat(), { onOptions(o.copy(length = it.roundToInt())) }, valueRange = 8f..64f, steps = 55)
            Toggle("Kleinbuchstaben (a–z)", "", o.lower) { onOptions(o.copy(lower = it)) }
            Toggle("Grossbuchstaben (A–Z)", "", o.upper) { onOptions(o.copy(upper = it)) }
            Toggle("Ziffern (0–9)", "", o.digits) { onOptions(o.copy(digits = it)) }
            Toggle("Sonderzeichen (!#\$%…)", "", o.symbols) { onOptions(o.copy(symbols = it)) }
            Toggle("Verwechselbare Zeichen vermeiden", "Ohne I, l, 1, O, 0", o.noAmbiguous) { onOptions(o.copy(noAmbiguous = it)) }
        } else {
            Text("Wörter: ${o.words}", style = MaterialTheme.typography.bodyLarge)
            Slider(o.words.toFloat(), { onOptions(o.copy(words = it.roundToInt())) }, valueRange = 4f..12f, steps = 7)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in listOf("-", " ", ".", "_")) FilterChip(o.separator == s, { onOptions(o.copy(separator = s)) }, label = { Text(if (s == " ") "Leerzeichen" else s) })
            }
            Toggle("Grossschreiben", "", o.capitalize) { onOptions(o.copy(capitalize = it)) }
            Toggle("Ziffer anhängen", "", o.addNumber) { onOptions(o.copy(addNumber = it)) }
            Hint("Wörter aus der EFF-Liste (7776 Wörter, 12,9 Bit je Wort).")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratorScreen(a: AppState, bottomBar: @Composable () -> Unit) {
    var opts by remember { mutableStateOf(a.settings.gen) }
    var pw by remember(opts) { mutableStateOf(Generator.generate(opts)) }
    Scaffold(
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = { TopAppBar(colors = appBarColors(), title = { Text("Generator", maxLines = 1) }) },
        bottomBar = bottomBar,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GeneratorControls(opts, pw, { opts = it; a.updateSettings(a.settings.copy(gen = it)) }, { pw = Generator.generate(opts) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { a.copy(pw, "Passwort") }) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Kopieren") }
                    OutlinedButton(onClick = { pw = Generator.generate(opts) }) { Text("Neu") }
                }
                Hint("Erzeugt mit dem kryptografischen Zufallsgenerator des Systems, ohne Verzerrung. Nichts wird gespeichert oder gesendet.")
            }
        }
    }
}
