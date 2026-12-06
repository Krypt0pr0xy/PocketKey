package app.pocketkey.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pocketkey.AppState
import app.pocketkey.Filter
import app.pocketkey.LocalSnackbar
import app.pocketkey.data.Entry
import app.pocketkey.data.EntryType
import app.pocketkey.data.Field
import app.pocketkey.data.Overview
import app.pocketkey.data.Strength
import app.pocketkey.data.Totp
import app.pocketkey.platform.LocalServices
import app.pocketkey.platform.nowMillis
import app.pocketkey.ui.icons.Casino
import app.pocketkey.ui.icons.ContentCopy
import app.pocketkey.ui.icons.History
import app.pocketkey.ui.icons.OpenInNew
import app.pocketkey.ui.icons.Restore
import app.pocketkey.ui.icons.StarOutline
import app.pocketkey.ui.icons.Visibility
import app.pocketkey.ui.icons.VisibilityOff
import kotlinx.coroutines.delay

// ======================= Liste =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListPane(a: AppState, modifier: Modifier = Modifier, bottomBar: @Composable () -> Unit = {}, showFilters: Boolean = true, onOpen: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = a.rev
    val list = remember(a.rev, a.filter, a.folder, a.query) { a.visibleEntries() }
    var addMenu by remember { mutableStateOf(false) }
    var confirmEmpty by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { if (!LocalWide.current) SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(colors = appBarColors(), title = {
                Text(if (a.folder != null) a.folder!! else a.filter.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }, actions = {
                if (a.filter == Filter.TRASH && list.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Leeren", color = if (headerFilled()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.error) }
                IconButton(onClick = { a.lock() }) { Icon(Icons.Rounded.Lock, "Sperren") }
            })
        },
        floatingActionButton = {
            if (a.filter != Filter.TRASH) Box {
                FloatingActionButton(onClick = { addMenu = true }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Rounded.Add, "Neuer Eintrag") }
                DropdownMenu(addMenu, { addMenu = false }) {
                    for (t in EntryType.entries) DropdownMenuItem(text = { Text(t.label) }, leadingIcon = { Dot(typeColor(t)) }, onClick = {
                        addMenu = false; a.newType = t; a.selected = null; a.editing = ""
                    })
                }
            }
        },
        bottomBar = bottomBar,
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SearchField(a)
            if (showFilters) FilterRow(a)
            if (list.isEmpty()) EmptyHint(
                when {
                    a.query.isNotEmpty() -> "Nichts gefunden"
                    a.filter == Filter.TRASH -> "Papierkorb ist leer"
                    a.filter == Filter.WEAK -> "Keine schwachen Passwörter 👍"
                    a.filter == Filter.REUSED -> "Kein Passwort mehrfach verwendet 👍"
                    else -> "Noch keine Einträge.\nTippe auf + oder importiere unter Einstellungen."
                },
            ) else LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { o -> EntryRow(o, o.id == a.selected) { onOpen(o.id) } }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
    }
    if (confirmEmpty) ConfirmDialog("Papierkorb leeren?", "${list.size} Einträge werden auf allen Geräten endgültig gelöscht.", "Leeren", { confirmEmpty = false }) { a.emptyTrash() }
}

@Composable
private fun SearchField(a: AppState) {
    val cs = MaterialTheme.colorScheme
    TextField(
        a.query, { a.query = it }, singleLine = true, placeholder = { Text("Suchen") },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (a.query.isNotEmpty()) IconButton(onClick = { a.query = "" }) { Icon(Icons.Rounded.Clear, "Leeren") } },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(MaterialTheme.shapes.medium)
            .let { if (LocalSpec.current.border) it.border(1.dp, cs.outline.copy(alpha = 0.6f), MaterialTheme.shapes.medium) else it },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh, unfocusedContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
    )
}

@Composable
private fun FilterRow(a: AppState) {
    val counts = remember(a.rev) { a.counts() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (f in listOf(Filter.ALL, Filter.FAVORITES, Filter.TOTP, Filter.WEAK, Filter.REUSED, Filter.NOTES, Filter.CARDS, Filter.TRASH)) {
            val n = counts[f]
            if (f in setOf(Filter.WEAK, Filter.REUSED, Filter.TRASH, Filter.FAVORITES, Filter.TOTP) && (n ?: 0) == 0 && a.filter != f) continue
            FilterChip(a.filter == f, { a.filter = f; a.folder = null }, label = { Text(shortLabel(f) + if (n != null && n > 0) " $n" else "", maxLines = 1) })
        }
    }
}

fun shortLabel(f: Filter) = when (f) {
    Filter.ALL -> "Alle"; Filter.TOTP -> "2FA"; Filter.WEAK -> "Schwach"; Filter.REUSED -> "Doppelt"; Filter.NOTES -> "Notizen"
    else -> f.label
}

@Composable
private fun EntryRow(o: Overview, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sp = LocalSpec.current
    val color = typeColor(o.type)
    val inner: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (sp.layout == ListLayout.STRIPE) Box(Modifier.width(4.dp).height(40.dp).background(color, MaterialTheme.shapes.small)).also { Spacer(Modifier.width(10.dp)) }
            Monogram(o.title, color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(o.title.ifBlank { "Ohne Titel" }, fontWeight = sp.titleWeight, fontSize = (sp.titleSize - 1).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (o.favorite) { Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.Star, null, Modifier.size(15.dp), tint = Color(0xFFE0A100)) }
                }
                val sub = o.username.ifBlank { o.url.substringAfter("://").substringBefore('/') }.ifBlank { o.type.label }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (o.hasTotp) Tag("2FA", AccentColors[5], Modifier.padding(start = 6.dp))
            if (o.pwScore in 0..1) Tag("schwach", StrengthColors[0], Modifier.padding(start = 6.dp))
        }
    }
    when (sp.layout) {
        ListLayout.LIST -> Column(Modifier.fillMaxWidth().background(if (selected) cs.secondaryContainer else Color.Transparent).clickable(onClick = onClick)) {
            inner(); HorizontalDivider(Modifier.padding(start = 66.dp), color = cs.outlineVariant)
        }
        else -> Card(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
            colors = CardDefaults.cardColors(containerColor = if (selected) cs.secondaryContainer else if (sp.tintCards) lerpColor(cs.surfaceContainer, color, 0.06f) else cs.surfaceContainer),
            shape = MaterialTheme.shapes.medium, border = cardBorder(),
        ) { inner() }
    }
}

fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

// ======================= Ansicht =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailPane(a: AppState, id: String, modifier: Modifier = Modifier, onBack: (() -> Unit)?) {
    @Suppress("UNUSED_VARIABLE") val rev = a.rev
    val e = remember(a.rev, id) { a.entry(id) } ?: run { EmptyHint("Eintrag nicht gefunden", modifier); return }
    val cs = MaterialTheme.colorScheme
    val svc = LocalServices.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showHistory by remember(id) { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { if (!LocalWide.current) SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(colors = appBarColors(), title = { Text(e.type.label, maxLines = 1) },
                navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück") } },
                actions = {
                    if (e.trashed == 0L) {
                        IconButton(onClick = { a.save(id, e.copy(favorite = !e.favorite)); a.selected = id }) {
                            Icon(if (e.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline, "Favorit", tint = if (e.favorite) Color(0xFFE0A100) else LocalContentColorOr())
                        }
                        IconButton(onClick = { a.editing = id }) { Icon(Icons.Rounded.Edit, "Bearbeiten") }
                    }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mehr") }
                    DropdownMenu(menu, { menu = false }) {
                        if (e.trashed == 0L) {
                            DropdownMenuItem(text = { Text("Duplizieren") }, onClick = { menu = false; a.save(null, e.copy(title = e.title + " (Kopie)", history = emptyList(), created = 0)) })
                            DropdownMenuItem(text = { Text("In den Papierkorb") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; a.trash(id); onBack?.invoke() })
                        } else {
                            DropdownMenuItem(text = { Text("Wiederherstellen") }, leadingIcon = { Icon(Icons.Rounded.Restore, null) }, onClick = { menu = false; a.restore(id) })
                            DropdownMenuItem(text = { Text("Endgültig löschen", color = cs.error) }, onClick = { menu = false; confirmDelete = true })
                        }
                    }
                })
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Monogram(e.title, typeColor(e.type), 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title.ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (e.folder.isNotBlank() || e.tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                            if (e.folder.isNotBlank()) Tag(e.folder, accentFor(e.folder))
                            for (t in e.tags.take(4)) Tag(t, cs.onSurfaceVariant)
                        }
                    }
                }
                if (e.trashed > 0) Card(colors = CardDefaults.cardColors(containerColor = cs.errorContainer)) {
                    Text("Im Papierkorb seit ${fmtDate(e.trashed, false)} – wird nach 30 Tagen endgültig gelöscht.", Modifier.padding(12.dp), color = cs.onErrorContainer)
                }
                FieldsCard {
                    if (e.username.isNotEmpty()) InfoRow(if (e.type == EntryType.WIFI) "Netzwerkname (SSID)" else "Benutzername", e.username, copy = { a.copy(e.username, "Benutzername", sensitive = false) })
                    if (e.password.isNotEmpty()) SecretRow(a, if (e.type == EntryType.WIFI) "WLAN-Passwort" else "Passwort", e.password, showStrength = true)
                    Totp.parse(e.totp)?.let { TotpRow(a, it) }
                    for (u in e.urls) InfoRow("Webseite", u, copy = { a.copy(u, "Adresse", sensitive = false) }, open = { svc.openUrl(if (u.contains("://")) u else "https://$u") })
                    for (f in e.fields) if (f.hidden) SecretRow(a, f.name, f.value) else InfoRow(f.name, f.value, copy = { a.copy(f.value, f.name, sensitive = false) })
                }
                if (e.notes.isNotBlank()) FieldsCard {
                    Hint("Notizen")
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(e.notes, style = MaterialTheme.typography.bodyLarge) }
                }
                if (e.history.isNotEmpty()) {
                    TextButton(onClick = { showHistory = !showHistory }) {
                        Icon(Icons.Rounded.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Passwortverlauf (${e.history.size})")
                    }
                    if (showHistory) FieldsCard { for (h in e.history) SecretRow(a, "bis ${fmtDate(h.changed)}", h.password) }
                }
                Hint("Geändert ${fmtTime(e.modified)} · erstellt ${fmtDate(e.created, false)}", Modifier.padding(top = 4.dp, bottom = 24.dp))
            }
        }
    }
    if (confirmDelete) ConfirmDialog("Endgültig löschen?", "„${e.title}“ wird auf allen Geräten gelöscht. Das lässt sich nicht rückgängig machen.", "Löschen", { confirmDelete = false }) { a.deleteForever(id); onBack?.invoke() }
}

@Composable
private fun LocalContentColorOr() = androidx.compose.material3.LocalContentColor.current

@Composable
private fun FieldsCard(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), border = cardBorder(), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
    }
}

@Composable
private fun InfoRow(label: String, value: String, copy: (() -> Unit)? = null, open: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(enabled = copy != null) { copy?.invoke() }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Hint(label)
            Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (open != null) IconButton(onClick = open) { Icon(Icons.Rounded.OpenInNew, "Öffnen") }
        if (copy != null) IconButton(onClick = copy) { Icon(Icons.Rounded.ContentCopy, "Kopieren") }
    }
}

@Composable
private fun SecretRow(a: AppState, label: String, value: String, showStrength: Boolean = false) {
    var show by remember(value) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { a.copy(value, label) }) {
            Hint(label)
            Text(if (show) value else "•".repeat(minOf(value.length, 14).coerceAtLeast(8)), style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace, maxLines = 4)
            if (showStrength) {
                val s = remember(value) { Strength.score(value) }
                StrengthBar(s, Strength.labels[s], Modifier.padding(top = 6.dp).widthIn(max = 220.dp))
            }
        }
        IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Verbergen" else "Anzeigen") }
        IconButton(onClick = { a.copy(value, label) }) { Icon(Icons.Rounded.ContentCopy, "Kopieren") }
    }
}

@Composable
private fun TotpRow(a: AppState, t: Totp) {
    var now by remember { mutableLongStateOf(nowMillis()) }
    LaunchedEffect(t) { while (true) { now = nowMillis(); delay(500) } }
    val code = t.code(now)
    val left = t.secondsLeft(now)
    Row(Modifier.fillMaxWidth().clickable { a.copy(code, "Einmalcode") }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Hint("Einmalcode (2FA)" + if (t.issuer.isNotBlank()) " · ${t.issuer}" else "")
            Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            LinearProgressIndicator(progress = { left / t.period.toFloat() }, modifier = Modifier.padding(top = 4.dp).widthIn(max = 160.dp).height(3.dp),
                color = if (left <= 5) StrengthColors[0] else MaterialTheme.colorScheme.primary)
        }
        Text("${left}s", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = { a.copy(code, "Einmalcode") }) { Icon(Icons.Rounded.ContentCopy, "Kopieren") }
    }
}

// ======================= Bearbeiten =======================

private fun template(t: EntryType): List<Field> = when (t) {
    EntryType.CARD -> listOf(Field("Karteninhaber", ""), Field("Kartennummer", "", true), Field("Gültig bis", ""), Field("Prüfnummer (CVC)", "", true), Field("PIN", "", true))
    EntryType.IDENTITY -> listOf(Field("Name", ""), Field("Geburtsdatum", ""), Field("Adresse", ""), Field("Telefon", ""), Field("E-Mail", ""), Field("Ausweisnummer", "", true))
    EntryType.WIFI -> listOf(Field("Sicherheit", "WPA2/WPA3"))
    else -> emptyList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditPane(a: AppState, id: String?, modifier: Modifier = Modifier, onDone: () -> Unit) {
    val orig = remember(id) { id?.let { a.entry(it) } ?: Entry(type = a.newType, fields = template(a.newType), folder = a.folder ?: "", favorite = a.filter == Filter.FAVORITES) }
    var title by remember(id) { mutableStateOf(orig.title) }
    var user by remember(id) { mutableStateOf(orig.username) }
    var pw by remember(id) { mutableStateOf(orig.password) }
    val urls = remember(id) { mutableStateListOf<String>().apply { addAll(orig.urls.ifEmpty { if (orig.type == EntryType.LOGIN) listOf("") else emptyList() }) } }
    var totp by remember(id) { mutableStateOf(orig.totp) }
    var notes by remember(id) { mutableStateOf(orig.notes) }
    val fields = remember(id) { mutableStateListOf<Field>().apply { addAll(orig.fields) } }
    var tags by remember(id) { mutableStateOf(orig.tags.joinToString(", ")) }
    var folder by remember(id) { mutableStateOf(orig.folder) }
    var gen by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val type = orig.type
    val totpOk = totp.isBlank() || Totp.parse(totp) != null
    fun build() = orig.copy(
        title = title.trim(), username = user.trim(), password = pw, urls = urls.map { it.trim() }.filter { it.isNotEmpty() },
        totp = totp.trim(), notes = notes, fields = fields.filter { it.name.isNotBlank() || it.value.isNotBlank() },
        tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct(), folder = folder.trim(),
    )
    val dirty = build() != orig.copy(urls = orig.urls.filter { it.isNotBlank() })
    fun close() { if (dirty) discard = true else onDone() }
    app.pocketkey.PlatformBackHandler(true) { close() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(colors = appBarColors(), title = { Text(if (id == null) "Neu: ${type.label}" else "Bearbeiten", maxLines = 1) },
                navigationIcon = { IconButton(onClick = ::close) { Icon(Icons.Rounded.Close, "Abbrechen") } },
                actions = {
                    TextButton(onClick = { a.save(id, build()); onDone() }, enabled = title.isNotBlank() && totpOk) {
                        Text("Speichern", fontWeight = FontWeight.Bold, color = if (headerFilled()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
                    }
                })
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (type == EntryType.LOGIN || type == EntryType.WIFI) {
                    OutlinedTextField(user, { user = it }, label = { Text(if (type == EntryType.WIFI) "Netzwerkname (SSID)" else "Benutzername / E-Mail") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
                    PasswordField(pw, { pw = it }, "Passwort", Modifier.fillMaxWidth(), trailingExtra = {
                        IconButton(onClick = { gen = true }) { Icon(Icons.Rounded.Casino, "Passwort erzeugen") }
                    })
                    if (pw.isNotEmpty()) { val s = Strength.score(pw); StrengthBar(s, "${Strength.labels[s]} · ca. ${Strength.bits(pw).toInt()} Bit") }
                }
                if (type == EntryType.LOGIN) {
                    urls.forEachIndexed { i, u ->
                        OutlinedTextField(u, { urls[i] = it }, label = { Text("Webseite") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                            trailingIcon = { if (urls.size > 1) IconButton(onClick = { urls.removeAt(i) }) { Icon(Icons.Rounded.Close, "Entfernen") } })
                    }
                    TextButton(onClick = { urls.add("") }) { Text("+ Weitere Webseite") }
                    OutlinedTextField(totp, { totp = it }, label = { Text("Zwei-Faktor-Geheimnis (TOTP)") }, singleLine = true, isError = !totpOk, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(if (!totpOk) "Ungültig: Base32-Geheimnis oder otpauth://-Link" else "Geheimschlüssel oder otpauth://-Link aus der Einrichtung der Zwei-Faktor-Anmeldung") },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                }
                fields.forEachIndexed { i, f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (f.hidden) PasswordField(f.value, { fields[i] = f.copy(value = it) }, f.name.ifBlank { "Feld" }, Modifier.fillMaxWidth())
                            else OutlinedTextField(f.value, { fields[i] = f.copy(value = it) }, label = { Text(f.name.ifBlank { "Feld" }) }, modifier = Modifier.fillMaxWidth())
                        }
                        FieldMenu(f, { fields[i] = it }, { fields.removeAt(i) })
                    }
                }
                var newField by remember { mutableStateOf(false) }
                TextButton(onClick = { newField = true }) { Text("+ Eigenes Feld") }
                if (newField) TextDialog("Neues Feld", label = "Feldname", onDismiss = { newField = false }) { n -> if (n.isNotBlank()) fields.add(Field(n.trim(), "")) }
                OutlinedTextField(notes, { notes = it }, label = { Text("Notizen") }, minLines = if (type == EntryType.NOTE) 8 else 3, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(folder, { folder = it }, label = { Text("Ordner") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val known = remember { a.folders() }.filter { it != folder && (folder.isBlank() || it.lowercase().startsWith(folder.lowercase())) }.take(6)
                if (known.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in known) FilterChip(false, { folder = k }, label = { Text(k) })
                }
                OutlinedTextField(tags, { tags = it }, label = { Text("Schlagwörter (durch Komma getrennt)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(40.dp))
            }
        }
    }
    if (gen) GeneratorDialog(a, { gen = false }) { pw = it }
    if (discard) ConfirmDialog("Änderungen verwerfen?", "Die Änderungen an diesem Eintrag gehen verloren.", "Verwerfen", { discard = false }) { onDone() }
}

@Composable
private fun FieldMenu(f: Field, onChange: (Field) -> Unit, onRemove: () -> Unit) {
    var m by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { m = true }) { Icon(Icons.Rounded.MoreVert, "Feld-Optionen") }
        DropdownMenu(m, { m = false }) {
            DropdownMenuItem(text = { Text(if (f.hidden) "Sichtbar anzeigen" else "Verbergen (vertraulich)") }, onClick = { m = false; onChange(f.copy(hidden = !f.hidden)) })
            DropdownMenuItem(text = { Text("Umbenennen") }, onClick = { m = false; rename = true })
            DropdownMenuItem(text = { Text("Entfernen") }, onClick = { m = false; onRemove() })
        }
    }
    if (rename) TextDialog("Feld umbenennen", f.name, "Feldname", onDismiss = { rename = false }) { onChange(f.copy(name = it.trim())) }
}

@Composable
fun GeneratorDialog(a: AppState, onDismiss: () -> Unit, onUse: (String) -> Unit) {
    var opts by remember { mutableStateOf(a.settings.gen) }
    var pw by remember(opts) { mutableStateOf(app.pocketkey.data.Generator.generate(opts)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Passwort erzeugen") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { GeneratorControls(opts, pw, { opts = it }, { pw = app.pocketkey.data.Generator.generate(opts) }) } },
        confirmButton = { Button(onClick = { a.updateSettings(a.settings.copy(gen = opts)); onUse(pw); onDismiss() }) { Text("Übernehmen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

