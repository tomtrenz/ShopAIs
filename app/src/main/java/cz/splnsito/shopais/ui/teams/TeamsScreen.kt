package cz.splnsito.shopais.ui.teams

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.splnsito.shopais.AppContainer
import cz.splnsito.shopais.domain.TeamRole
import cz.splnsito.shopais.ui.components.EmptyState
import cz.splnsito.shopais.ui.components.SyncBanner
import cz.splnsito.shopais.ui.components.TextInputDialog
import cz.splnsito.shopais.ui.components.Wordmark
import cz.splnsito.shopais.ui.components.toUserMessage
import kotlinx.coroutines.launch

private val teamEmojis = listOf("🏡", "👨‍👩‍👧", "🧺", "🍎", "🥖", "🧀", "🥕", "🍋")
fun teamEmoji(id: String) = teamEmojis[(id.hashCode() and 0x7fffffff) % teamEmojis.size]

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamsScreen(
    c: AppContainer,
    pendingJoinCode: String?,
    onJoinCodeConsumed: () -> Unit,
    openTeam: (String) -> Unit,
    openProfile: () -> Unit,
) {
    val teams by c.teams.observeTeams().collectAsStateWithLifecycle(emptyList())
    val sync by c.syncEngine.state.collectAsStateWithLifecycle()
    val pending by c.shopping.observePendingCount().collectAsStateWithLifecycle(0)
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var joinCode by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(pendingJoinCode) {
        if (pendingJoinCode != null) { joinCode = pendingJoinCode; onJoinCodeConsumed() }
    }
    val update by c.updates.available.collectAsStateWithLifecycle()
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    LaunchedEffect(Unit) { c.scheduler.requestSync(); c.updates.check() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Wordmark(26.sp) },
                actions = { IconButton(openProfile) { Icon(Icons.Default.AccountCircle, "Profil") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { dialogError = null; showCreate = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Nový tým") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SyncBanner(sync.offline, pending)
            update?.let { u ->
                androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Je k dispozici verze ${u.version}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        androidx.compose.material3.TextButton({ uri.openUri(cz.splnsito.shopais.update.UpdateChecker.STABLE_APK_URL) }) { Text("Stáhnout") }
                        androidx.compose.material3.TextButton({ c.updates.dismiss() }) { Text("Později") }
                    }
                }
            }
            if (teams.isEmpty()) {
                Box(Modifier.weight(1f)) {
                    EmptyState("🏡", "Zatím nejste v žádném týmu", "Založte tým pro svou domácnost, nebo se připojte kódem, který vám někdo poslal.")
                }
                OutlinedButton({ dialogError = null; joinCode = "" }, Modifier.fillMaxWidth().padding(24.dp, 0.dp, 24.dp, 96.dp)) {
                    Icon(Icons.Default.GroupAdd, null); Spacer(Modifier.width(8.dp)); Text("Připojit se kódem")
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Text("Vaše týmy", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(4.dp, 4.dp, 0.dp, 4.dp))
                    }
                    items(teams, key = { it.id }) { t ->
                        Card(
                            Modifier.fillMaxWidth().clickable { openTeam(t.id) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                            elevation = CardDefaults.cardElevation(1.dp),
                        ) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(48.dp)) {
                                    Box(contentAlignment = Alignment.Center) { Text(teamEmoji(t.id), fontSize = 24.sp) }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.name, style = MaterialTheme.typography.titleMedium)
                                    Text(TeamRole.of(t.myRole).label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                    item {
                        OutlinedButton({ dialogError = null; joinCode = "" }, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Icon(Icons.Default.GroupAdd, null); Spacer(Modifier.width(8.dp)); Text("Připojit se kódem")
                        }
                    }
                }
            }
        }
    }

    if (showCreate) TextInputDialog(
        title = "Nový tým", label = "Název (např. My, Rodiče, Bráchové)", confirm = "Vytvořit",
        error = dialogError, busy = busy, onDismiss = { showCreate = false },
    ) { name ->
        busy = true
        scope.launch {
            try { val id = c.teams.createTeam(name); showCreate = false; openTeam(id) }
            catch (e: Exception) { dialogError = e.toUserMessage() }
            finally { busy = false }
        }
    }

    joinCode?.let { initial ->
        TextInputDialog(
            title = "Připojit se k týmu", label = "Kód pozvánky", confirm = "Připojit", initial = initial,
            supporting = "Kód vám pošle správce týmu.", error = dialogError, busy = busy,
            capitalization = KeyboardCapitalization.Characters, onDismiss = { joinCode = null },
        ) { code ->
            busy = true
            scope.launch {
                try { val id = c.teams.joinWithCode(code); joinCode = null; openTeam(id) }
                catch (e: Exception) { dialogError = e.toUserMessage() }
                finally { busy = false }
            }
        }
    }
}
