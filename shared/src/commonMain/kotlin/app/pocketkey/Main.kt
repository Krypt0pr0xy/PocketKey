package app.pocketkey

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.pocketkey.platform.LocalServices
import app.pocketkey.ui.DetailPane
import app.pocketkey.ui.Dot
import app.pocketkey.ui.EditPane
import app.pocketkey.ui.EmptyHint
import app.pocketkey.ui.GeneratorScreen
import app.pocketkey.ui.ListPane
import app.pocketkey.ui.LocalWide
import app.pocketkey.ui.LockScreen
import app.pocketkey.ui.Panes
import app.pocketkey.ui.SettingsScreen
import app.pocketkey.ui.SetupScreen
import app.pocketkey.ui.SyncScreen
import app.pocketkey.ui.accentFor
import app.pocketkey.ui.icons.Casino
import app.pocketkey.ui.icons.ChevronLeft
import app.pocketkey.ui.icons.ChevronRight
import app.pocketkey.ui.icons.Folder
import app.pocketkey.ui.icons.Key
import app.pocketkey.ui.icons.Shield
import app.pocketkey.ui.icons.Sync
import app.pocketkey.ui.icons.Timer
import app.pocketkey.ui.icons.DeleteForever
import app.pocketkey.ui.icons.History

val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

@Composable expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
@Composable expect fun UpdateCheck(auto: Boolean)

/**
 * Wurzel der Oberfläche: Einrichtung → Sperrbildschirm → Tresor.
 * Schmal (Handy): Liste → Eintrag, Leiste unten. Breit (PC/Tablet): Seitenleiste | Liste | Eintrag.
 */
@Composable
fun App(a: AppState) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(a.message) {
        val m = a.message ?: return@LaunchedEffect
        snack.currentSnackbarData?.dismiss()
        snack.showSnackbar(m)
        if (a.message == m) a.message = null
    }
    val base = LocalDensity.current
    CompositionLocalProvider(LocalSnackbar provides snack, LocalDensity provides Density(base.density, base.fontScale * a.settings.textScale)) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); a.touch() } }
            },
        ) {
            when {
                !a.hasVault -> SetupScreen(a)
                !a.unlocked -> LockScreen(a)
                else -> Unlocked(a)
            }
            if (!a.unlocked) SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}

@Composable
private fun Unlocked(a: AppState) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 860.dp
        PlatformBackHandler(enabled = a.tab != Tab.VAULT || (!wide && (a.selected != null || a.editing != null))) {
            when {
                a.editing != null -> a.editing = null
                a.tab != Tab.VAULT -> a.tab = Tab.VAULT
                a.selected != null -> a.selected = null
            }
        }
        if (wide) CompositionLocalProvider(LocalWide provides true) {
            Box(Modifier.fillMaxSize()) {
                DesktopShell(a)
                SnackbarHost(LocalSnackbar.current, Modifier.align(Alignment.BottomCenter).padding(16.dp))
            }
        } else when {
            a.tab != Tab.VAULT -> Content(a) { BottomBar(a) }
            a.editing != null -> EditPane(a, a.editing!!.ifEmpty { null }) { a.editing = null }
            a.selected != null -> DetailPane(a, a.selected!!, onBack = { a.selected = null })
            else -> ListPane(a, bottomBar = { BottomBar(a) }) { a.selected = it }
        }
    }
}

@Composable
private fun DesktopShell(a: AppState) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize()) {
        Sidebar(a, a.settings.sidebarCollapsed) { a.updateSettings(a.settings.copy(sidebarCollapsed = it)) }
        VerticalDivider(color = cs.outlineVariant)
        if (a.tab == Tab.VAULT) {
            ListPane(a, Modifier.width(360.dp).fillMaxHeight(), showFilters = false) { a.selected = it; a.editing = null }
            VerticalDivider(color = cs.outlineVariant)
            Box(Modifier.weight(1f).fillMaxHeight().background(Panes.editor())) {
                val ed = a.editing
                val sel = a.selected
                when {
                    ed != null -> EditPane(a, ed.ifEmpty { null }) { a.editing = null }
                    sel != null -> DetailPane(a, sel, onBack = null)
                    else -> EmptyHint("Eintrag auswählen")
                }
            }
        } else Box(Modifier.weight(1f)) { Content(a) {} }
    }
}

@Composable
private fun Sidebar(a: AppState, collapsed: Boolean, setCollapsed: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val st by a.sync.status.collectAsState()
    val counts = remember(a.rev) { a.counts() }
    val folders = remember(a.rev) { a.folders() }
    val online = st.online.size
    fun pick(f: Filter) { a.tab = Tab.VAULT; a.filter = f; a.folder = null }
    if (collapsed) {
        Column(Modifier.width(56.dp).fillMaxHeight().background(Panes.sidebar()), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = { setCollapsed(false) }, Modifier.padding(top = 4.dp)) { Icon(Icons.Rounded.ChevronRight, "Seitenleiste ausklappen") }
            RailIcon(Icons.Rounded.Key, "Tresor", a.tab == Tab.VAULT) { pick(Filter.ALL) }
            RailIcon(Icons.Rounded.Casino, "Generator", a.tab == Tab.GENERATOR) { a.tab = Tab.GENERATOR }
            BadgedBox(badge = { if (online > 0) Badge { Text("$online") } }) { RailIcon(Icons.Rounded.Sync, "Sync", a.tab == Tab.SYNC) { a.tab = Tab.SYNC } }
            RailIcon(Icons.Rounded.Settings, "Einstellungen", a.tab == Tab.SETTINGS) { a.tab = Tab.SETTINGS }
            Spacer(Modifier.weight(1f))
            RailIcon(Icons.Rounded.Lock, "Sperren", false) { a.lock() }
            Spacer(Modifier.height(8.dp))
        }
        return
    }
    Column(Modifier.width(250.dp).fillMaxHeight().background(Panes.sidebar())) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, null, Modifier.size(20.dp), tint = cs.primary)
            Spacer(Modifier.width(10.dp))
            Text("PocketKey", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { setCollapsed(true) }) { Icon(Icons.Rounded.ChevronLeft, "Seitenleiste einklappen", tint = cs.onSurfaceVariant) }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                NavRow(Icons.Rounded.Key, "Alle Einträge", "${counts[Filter.ALL] ?: 0}", a.tab == Tab.VAULT && a.filter == Filter.ALL && a.folder == null) { pick(Filter.ALL) }
                NavRow(Icons.Rounded.Star, "Favoriten", "${counts[Filter.FAVORITES] ?: 0}", a.tab == Tab.VAULT && a.filter == Filter.FAVORITES) { pick(Filter.FAVORITES) }
                NavRow(Icons.Rounded.Timer, "Zwei-Faktor-Codes", "${counts[Filter.TOTP] ?: 0}", a.tab == Tab.VAULT && a.filter == Filter.TOTP) { pick(Filter.TOTP) }
                Section("ARTEN")
                for (f in listOf(Filter.LOGINS, Filter.NOTES, Filter.CARDS, Filter.IDENTITIES, Filter.WIFI))
                    NavRow(null, f.label, "", a.tab == Tab.VAULT && a.filter == f, dot = app.pocketkey.ui.typeColor(typeOf(f))) { pick(f) }
                if (folders.isNotEmpty()) Section("ORDNER")
                for (fo in folders) NavRow(Icons.Rounded.Folder, fo, "", a.tab == Tab.VAULT && a.folder == fo, tint = accentFor(fo)) { a.tab = Tab.VAULT; a.filter = Filter.ALL; a.folder = fo }
                Section("SICHERHEIT")
                NavRow(Icons.Rounded.Warning, "Schwache Passwörter", "${counts[Filter.WEAK] ?: 0}", a.tab == Tab.VAULT && a.filter == Filter.WEAK) { pick(Filter.WEAK) }
                NavRow(Icons.Rounded.History, "Mehrfach verwendet", "${counts[Filter.REUSED] ?: 0}", a.tab == Tab.VAULT && a.filter == Filter.REUSED) { pick(Filter.REUSED) }
                NavRow(Icons.Rounded.DeleteForever, "Papierkorb", "${counts[Filter.TRASH] ?: 0}", a.tab == Tab.VAULT && a.filter == Filter.TRASH) { pick(Filter.TRASH) }
                Spacer(Modifier.height(10.dp))
                NavRow(Icons.Rounded.Casino, "Generator", "", a.tab == Tab.GENERATOR) { a.tab = Tab.GENERATOR }
                NavRow(Icons.Rounded.Sync, "Sync", if (online > 0) "$online online" else if (!a.settings.syncEnabled) "aus" else "", a.tab == Tab.SYNC, dot = if (online > 0) Color(0xFF2EA66F) else null) { a.tab = Tab.SYNC }
                NavRow(Icons.Rounded.Settings, "Einstellungen", "", a.tab == Tab.SETTINGS) { a.tab = Tab.SETTINGS }
            }
        }
        NavRow(Icons.Rounded.Lock, "Sperren", "", false) { a.lock() }
        Spacer(Modifier.height(8.dp))
    }
}

private fun typeOf(f: Filter) = when (f) {
    Filter.NOTES -> app.pocketkey.data.EntryType.NOTE; Filter.CARDS -> app.pocketkey.data.EntryType.CARD
    Filter.IDENTITIES -> app.pocketkey.data.EntryType.IDENTITY; Filter.WIFI -> app.pocketkey.data.EntryType.WIFI
    else -> app.pocketkey.data.EntryType.LOGIN
}

@Composable
private fun Section(t: String) {
    Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 18.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun NavRow(icon: ImageVector?, label: String, extra: String, selected: Boolean, dot: Color? = null, tint: Color? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(MaterialTheme.shapes.small)
            .background(if (selected) cs.secondaryContainer else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = tint ?: if (selected) cs.primary else cs.onSurfaceVariant)
        else if (dot != null) Box(Modifier.size(19.dp), contentAlignment = Alignment.Center) { Dot(dot, 9) }
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f), maxLines = 1)
        if (icon != null && dot != null) { Dot(dot, 7); Spacer(Modifier.width(6.dp)) }
        if (extra.isNotEmpty() && extra != "0") Text(extra, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun RailIcon(icon: ImageVector, desc: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    IconButton(onClick = onClick, Modifier.padding(vertical = 2.dp).clip(MaterialTheme.shapes.small).background(if (selected) cs.secondaryContainer else Color.Transparent)) {
        Icon(icon, desc, tint = if (selected) cs.primary else cs.onSurfaceVariant)
    }
}

@Composable
private fun Content(a: AppState, bottomBar: @Composable () -> Unit) {
    when (a.tab) {
        Tab.GENERATOR -> GeneratorScreen(a, bottomBar)
        Tab.SYNC -> SyncScreen(a, bottomBar)
        Tab.SETTINGS -> SettingsScreen(a, bottomBar)
        Tab.VAULT -> {}
    }
}

@Composable
private fun BottomBar(a: AppState) {
    val st by a.sync.status.collectAsState()
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        for (t in Tab.entries) NavigationBarItem(
            selected = a.tab == t, onClick = { a.tab = t },
            icon = {
                when (t) {
                    Tab.VAULT -> Icon(Icons.Rounded.Key, null)
                    Tab.GENERATOR -> Icon(Icons.Rounded.Casino, null)
                    Tab.SYNC -> BadgedBox(badge = { if (st.online.isNotEmpty()) Badge { Text("${st.online.size}") } }) { Icon(Icons.Rounded.Sync, null) }
                    Tab.SETTINGS -> Icon(Icons.Rounded.Settings, null)
                }
            },
            label = { Text(t.label, maxLines = 1, softWrap = false) },
            colors = NavigationBarItemDefaults.colors(
                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                selectedTextColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Suppress("unused") private val keepServices = LocalServices
