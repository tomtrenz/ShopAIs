package cz.splnsito.shopais.ui.team

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.splnsito.shopais.AppContainer
import cz.splnsito.shopais.data.local.ListWithCounts
import cz.splnsito.shopais.domain.TeamRole
import cz.splnsito.shopais.ui.components.ConfirmDialog
import cz.splnsito.shopais.ui.components.EmptyState
import cz.splnsito.shopais.ui.components.SyncBanner
import cz.splnsito.shopais.ui.components.TextInputDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TeamScreen(c: AppContainer, teamId: String, back: () -> Unit, openList: (String) -> Unit, openMembers: () -> Unit) {
    val team by c.teams.observeTeam(teamId).collectAsStateWithLifecycle(null)
    val lists by c.shopping.observeLists(teamId).collectAsStateWithLifecycle(emptyList())
    val sync by c.syncEngine.state.collectAsStateWithLifecycle()
    val pending by c.shopping.observePendingCount().collectAsStateWithLifecycle(0)
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ListWithCounts?>(null) }
    var deleting by remember { mutableStateOf<ListWithCounts?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val isAdmin = team?.myRole == TeamRole.ADMIN.code
    val me = c.auth.currentUserId

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(team?.name ?: "") },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
                actions = { IconButton(openMembers) { Icon(Icons.Default.Group, "Členové a pozvánky") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showCreate = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Nový seznam") })
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SyncBanner(sync.offline, pending)
            if (lists.isEmpty()) {
                EmptyState("📝", "Žádné nákupní seznamy", "Vytvořte první seznam, třeba „Týdenní nákup“ nebo „Grilovačka“.")
            } else LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(lists, key = { it.id }) { l ->
                    Card(
                        Modifier.fillMaxWidth().combinedClickable(onClick = { openList(l.id) }, onLongClick = { menuFor = l.id }),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                        elevation = CardDefaults.cardElevation(1.dp),
                    ) {
                        Column(Modifier.padding(16.dp, 12.dp, 4.dp, 16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(l.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        when {
                                            l.total == 0 -> "Prázdný seznam"
                                            l.bought == l.total -> "Vše koupeno ✓"
                                            else -> "Koupeno ${l.bought} z ${l.total}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box {
                                    IconButton({ menuFor = l.id }) { Icon(Icons.Default.MoreVert, "Možnosti") }
                                    DropdownMenu(menuFor == l.id, { menuFor = null }) {
                                        DropdownMenuItem({ Text("Přejmenovat") }, { menuFor = null; renaming = l })
                                        if (isAdmin || l.createdBy == me) {
                                            DropdownMenuItem({ Text("Smazat seznam") }, { menuFor = null; deleting = l })
                                        }
                                    }
                                }
                            }
                            if (l.total > 0) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { l.bought.toFloat() / l.total },
                                    modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) TextInputDialog("Nový seznam", "Název seznamu", "Vytvořit", onDismiss = { showCreate = false }) { name ->
        showCreate = false
        scope.launch { openList(c.shopping.createList(teamId, name)) }
    }
    renaming?.let { l ->
        TextInputDialog("Přejmenovat seznam", "Název seznamu", "Uložit", initial = l.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            scope.launch { c.shopping.renameList(l.id, name) }
        }
    }
    deleting?.let { l ->
        ConfirmDialog("Smazat seznam?", "Seznam „${l.name}“ i všechny jeho položky zmizí všem členům týmu.", "Smazat", { deleting = null }) {
            deleting = null
            scope.launch { c.shopping.deleteList(l.id) }
        }
    }
}
