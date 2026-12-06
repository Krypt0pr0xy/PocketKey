package app.pocketkey.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pocketkey.data.EntryType
import app.pocketkey.platform.nowMillis
import app.pocketkey.platform.tzOffsetMinutes
import app.pocketkey.ui.icons.Visibility
import app.pocketkey.ui.icons.VisibilityOff

/** Farben für Eintragsarten / Ordner. */
val AccentColors = listOf(
    Color(0xFF3D5CFF), Color(0xFFD9481F), Color(0xFF2EA66F), Color(0xFF9C4DCC),
    Color(0xFFE0A100), Color(0xFF2A9DB0), Color(0xFFD6336C), Color(0xFF6B7280),
)

fun accentFor(s: String): Color = AccentColors[((s.hashCode() % AccentColors.size) + AccentColors.size) % AccentColors.size]

fun typeColor(t: EntryType) = when (t) {
    EntryType.LOGIN -> AccentColors[0]; EntryType.NOTE -> AccentColors[4]; EntryType.CARD -> AccentColors[1]
    EntryType.IDENTITY -> AccentColors[3]; EntryType.WIFI -> AccentColors[5]
}

val StrengthColors = listOf(Color(0xFFD63B3B), Color(0xFFE07A1F), Color(0xFFD9B100), Color(0xFF5CB85C), Color(0xFF2EA66F))

@Composable
fun Header(t: String, modifier: Modifier = Modifier) {
    Text(t, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = modifier)
}

@Composable
fun Hint(t: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(t, style = MaterialTheme.typography.bodySmall, color = color, modifier = modifier)
}

@Composable
fun Toggle(title: String, sub: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub.isNotEmpty()) Hint(sub)
        }
        Switch(checked = value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun Dot(color: Color, size: Int = 10) { Box(Modifier.size(size.dp).background(color, CircleShape)) }

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Runder Buchstabe/Symbol als Platzhalter-Logo eines Eintrags. */
@Composable
fun Monogram(title: String, color: Color, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Text(title.trim().take(1).uppercase().ifEmpty { "?" }, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

/** Passwortfeld mit Auge (anzeigen/verbergen). */
@Composable
fun PasswordField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done, onDone: () -> Unit = {}, isError: Boolean = false, mono: Boolean = true,
    trailingExtra: @Composable (() -> Unit)? = null,
) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true, isError = isError, modifier = modifier,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }, onNext = { onDone() }),
        textStyle = if (mono && show) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
        trailingIcon = {
            Row {
                trailingExtra?.invoke()
                IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Verbergen" else "Anzeigen") }
            }
        },
    )
}

/** Stärke-Balken 0..4. */
@Composable
fun StrengthBar(score: Int, label: String? = null, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0..4) Box(Modifier.weight(1f).fillMaxSize().clip(CircleShape).background(if (score >= i && score >= 0) StrengthColors[score.coerceIn(0, 4)] else MaterialTheme.colorScheme.outlineVariant))
        }
        if (label != null) Hint(label, Modifier.padding(top = 3.dp))
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onOk(); onDismiss() }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
fun TextDialog(title: String, initial: String = "", label: String = "Name", confirm: String = "OK", onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onOk(t); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** QR-Code zeichnen (Matrix von der Plattform). */
@Composable
fun QrCode(matrix: Array<BooleanArray>, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size).background(Color.White).padding(8.dp)) {
        val n = matrix.size
        val cell = this.size.minDimension / n
        for (y in 0 until n) for (x in 0 until n) if (matrix[y][x]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
    }
}

// ---------- Zeit ----------

private fun civil(days: Long): Triple<Int, Int, Int> {
    val z = days + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val y = yoe + era * 400
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    return Triple((if (m <= 2) y + 1 else y).toInt(), m.toInt(), d.toInt())
}

fun fmtDate(t: Long, withTime: Boolean = true): String {
    val local = t + tzOffsetMinutes(t) * 60_000L
    val days = local.floorDiv(86_400_000L)
    val (y, m, d) = civil(days)
    val msOfDay = local - days * 86_400_000L
    val hh = (msOfDay / 3_600_000).toInt(); val mm = ((msOfDay / 60_000) % 60).toInt()
    fun p(x: Int) = x.toString().padStart(2, '0')
    return "${p(d)}.${p(m)}.$y" + if (withTime) " ${p(hh)}:${p(mm)}" else ""
}

fun fmtTime(t: Long): String {
    if (t <= 1) return "–"
    val d = nowMillis() - t
    return when {
        d < 0 -> fmtDate(t)
        d < 60_000 -> "gerade eben"
        d < 3_600_000 -> "vor ${d / 60_000} Min."
        d < 86_400_000 -> "vor ${d / 3_600_000} Std."
        else -> fmtDate(t)
    }
}
