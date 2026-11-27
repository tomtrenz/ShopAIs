package cz.splnsito.shopais.ui.team

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.splnsito.shopais.AppContainer
import cz.splnsito.shopais.domain.AppInfo
import cz.splnsito.shopais.domain.TeamRole
import cz.splnsito.shopais.ui.components.ConfirmDialog
import cz.splnsito.shopais.ui.components.TextInputDialog
import cz.splnsito.shopais.ui.components.toUserMessage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembersScreen(c: AppContainer, teamId: String, back: () -> Unit, onLeft: () -> Unit) {
    val team by c.teams.observeTeam(teamId).collectAsStateWithLifecycle(null)
    val members by c.teams.observeMembers(teamId).collectAsStateWithLifecycle(emptyList())
    val me = c.auth.currentUserId
    val isAdmin = team?.myRole == TeamRole.ADMIN.code
    var invite by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String, suspend () -> Unit>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current

    fun run(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { snackbar.showSnackbar(e.toUserMessage()) } finally { busy = false }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Členové týmu") },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(team?.name ?: "", style = MaterialTheme.typography.headlineMedium)
                    Text("${members.size} ${if (members.size in 2..4) "členové" else if (members.size == 1) "člen" else "členů"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (isAdmin) {
                        Spacer(Modifier.height(16.dp))
                        Button({ run { invite = c.teams.createInvite(teamId) } }, Modifier.fillMaxWidth(), enabled = !busy) {
                            Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Pozvat do týmu")
                        }
                    }
                }
            }
            items(members, key = { it.userId }) { m ->
                ListItem(
                    headlineContent = { Text(m.displayName + if (m.userId == me) " (vy)" else "") },
                    supportingContent = { Text(TeamRole.of(m.role).label) },
                    leadingContent = {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(m.displayName.take(1).uppercase(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    },
                    trailingContent = if (isAdmin && m.userId != me) {
                        {
                            Box {
                                IconButton({ menuFor = m.userId }) { Icon(Icons.Default.MoreVert, "Možnosti člena") }
                                DropdownMenu(menuFor == m.userId, { menuFor = null }) {
                                    if (m.role == TeamRole.MEMBER.code) DropdownMenuItem({ Text("Udělat správcem") }, {
                                        menuFor = null; run { c.teams.setRole(teamId, m.userId, TeamRole.ADMIN.code) }
                                    }) else DropdownMenuItem({ Text("Změnit na člena") }, {
                                        menuFor = null; run { c.teams.setRole(teamId, m.userId, TeamRole.MEMBER.code) }
                                    })
                                    DropdownMenuItem({ Text("Odebrat z týmu") }, {
                                        menuFor = null
                                        confirm = "Odebrat ${m.displayName} z týmu?" to suspend { c.teams.removeMember(teamId, m.userId) }
                                    })
                                }
                            }
                        }
                    } else null,
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                if (isAdmin) ListItem(
                    headlineContent = { Text("Přejmenovat tým") },
                    leadingContent = { Icon(Icons.Default.Edit, null) },
                    modifier = Modifier.padding(0.dp),
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                    trailingContent = { TextButton({ renaming = true }) { Text("Upravit") } },
                )
                ListItem(
                    headlineContent = { Text("Opustit tým") },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.Logout, null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                    trailingContent = {
                        TextButton({
                            confirm = "Opustit tým „${team?.name}“?" to suspend { c.teams.leaveTeam(teamId); onLeft() }
                        }) { Text("Opustit") }
                    },
                )
                if (isAdmin) ListItem(
                    headlineContent = { Text("Smazat tým", color = MaterialTheme.colorScheme.error) },
                    supportingContent = { Text("Smaže všechny seznamy všem členům.") },
                    leadingContent = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                    trailingContent = {
                        TextButton({
                            confirm = "Smazat tým „${team?.name}“ natrvalo?" to suspend { c.teams.deleteTeam(teamId); onLeft() }
                        }) { Text("Smazat", color = MaterialTheme.colorScheme.error) }
                    },
                )
            }
        }
    }

    invite?.let { code ->
        val pretty = code.chunked(4).joinToString("-")
        val link = "${AppInfo.INVITE_SCHEME}://join/$code"
        AlertDialog(
            onDismissRequest = { invite = null },
            title = { Text("Pozvánka do týmu") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("Kód platí 7 dní a lze ho použít až 20×.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                        Text(pretty, fontSize = 30.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton({ scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("kód", code))) } }) { Text("Kopírovat kód") }
                }
            },
            confirmButton = {
                Button({
                    val text = "Připoj se k týmu „${team?.name}“ v aplikaci ${AppInfo.NAME}.\nKód: $pretty\nNebo otevři odkaz: $link"
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Sdílet pozvánku"))
                }) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text("Sdílet") }
            },
            dismissButton = { TextButton({ invite = null }) { Text("Hotovo") } },
        )
    }
    if (renaming) TextInputDialog("Přejmenovat tým", "Název týmu", "Uložit", initial = team?.name ?: "", onDismiss = { renaming = false }) { name ->
        renaming = false; run { c.teams.renameTeam(teamId, name) }
    }
    confirm?.let { (title, action) ->
        ConfirmDialog(title, "Tuto akci nelze vrátit zpět.", "Potvrdit", { confirm = null }) {
            confirm = null; run(action)
        }
    }
}
