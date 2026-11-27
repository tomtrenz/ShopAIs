package cz.splnsito.shopais.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.splnsito.shopais.AppContainer
import cz.splnsito.shopais.BuildConfig
import cz.splnsito.shopais.ui.components.ConfirmDialog
import cz.splnsito.shopais.ui.components.Wordmark
import cz.splnsito.shopais.ui.components.toUserMessage
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(c: AppContainer, back: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val pending by c.shopping.observePendingCount().collectAsStateWithLifecycle(0)
    val sync by c.syncEngine.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try { c.auth.loadProfile()?.let { name = it.displayName } } catch (e: Exception) { message = e.toUserMessage() }
        loaded = true
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Profil") },
            navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("E-mail", style = MaterialTheme.typography.labelLarge)
            Text(c.auth.currentEmail ?: "", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Jméno viditelné v týmu") }, singleLine = true, enabled = loaded)
            Spacer(Modifier.height(8.dp))
            Button({
                scope.launch {
                    message = try { c.auth.updateDisplayName(name); c.syncEngine.refreshTeams(); "Uloženo." } catch (e: Exception) { e.toUserMessage() }
                }
            }, enabled = loaded && name.isNotBlank()) { Text("Uložit jméno") }
            message?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.primary) }

            Spacer(Modifier.height(24.dp)); HorizontalDivider(); Spacer(Modifier.height(16.dp))
            Text("Synchronizace", style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    append(if (sync.offline) "Offline" else "Online")
                    sync.lastSuccessAt?.let {
                        append(" · naposledy ")
                        append(DateTimeFormatter.ofPattern("d. M. HH:mm:ss").withZone(ZoneId.systemDefault()).format(it))
                    }
                    append("\nNeodeslané změny: $pending")
                    sync.lastError?.let { append("\nPoslední chyba: $it") }
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ scope.launch { c.syncEngine.syncNow() } }) { Text("Synchronizovat teď") }

            Spacer(Modifier.height(24.dp)); HorizontalDivider(); Spacer(Modifier.height(16.dp))
            OutlinedButton({ if (pending > 0) confirmLogout = true else scope.launch { c.auth.signOut() } }, Modifier.fillMaxWidth()) {
                Text("Odhlásit se")
            }
            Spacer(Modifier.height(32.dp))
            Wordmark(20.sp)
            Text("Verze ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (confirmLogout) ConfirmDialog(
        "Odhlásit se?", "Máte $pending neodeslaných změn. Po odhlášení se z telefonu smažou. Nejdřív se raději připojte k internetu.",
        "Přesto odhlásit", { confirmLogout = false },
    ) { confirmLogout = false; scope.launch { c.auth.signOut() } }
}
