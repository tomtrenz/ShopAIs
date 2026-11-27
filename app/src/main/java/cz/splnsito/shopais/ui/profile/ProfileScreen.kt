package cz.splnsito.shopais.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import cz.splnsito.shopais.data.repo.GoogleSignIn
import cz.splnsito.shopais.data.repo.GoogleSignInCancelled
import cz.splnsito.shopais.ui.auth.GoogleG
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
    var confirmDelete by remember { mutableStateOf(false) }
    val pending by c.shopping.observePendingCount().collectAsStateWithLifecycle(0)
    val sync by c.syncEngine.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as FragmentActivity
    var providers by remember { mutableStateOf<List<String>>(emptyList()) }
    var accountMsg by remember { mutableStateOf<String?>(null) }
    val lockEnabled by c.appLock.enabled.collectAsStateWithLifecycle()
    val lockAvailable = remember { c.appLock.isAvailable(activity) }

    LaunchedEffect(Unit) {
        try { c.auth.loadProfile()?.let { name = it.displayName } } catch (e: Exception) { message = e.toUserMessage() }
        loaded = true
        providers = runCatching { c.auth.linkedProviders() }.getOrDefault(emptyList())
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
            Text("Přihlašování a zabezpečení", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Způsoby přihlášení: " + providers.joinToString { if (it == "google") "Google" else if (it == "email") "e-mail a heslo" else it }
                    .ifEmpty { "…" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (GoogleSignIn.isConfigured && providers.isNotEmpty() && "google" !in providers) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton({
                    accountMsg = null
                    scope.launch {
                        accountMsg = try {
                            c.auth.linkGoogle(GoogleSignIn.requestIdToken(activity))
                            providers = c.auth.linkedProviders()
                            "Účet je propojený s Googlem. Příště se můžete přihlásit i tlačítkem Google."
                        } catch (_: GoogleSignInCancelled) { null } catch (e: Exception) { e.toUserMessage() }
                    }
                }) { GoogleG(); Spacer(Modifier.width(8.dp)); Text("Propojit s Google účtem") }
            }
            accountMsg?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Zamykat otiskem prstu", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (lockAvailable) "Při otevření aplikace a po 30 s na pozadí. Jen v tomto telefonu."
                        else "Telefon nemá nastavený otisk prstu ani zámek obrazovky.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(lockEnabled, { want ->
                    scope.launch {
                        // Zapnutí i vypnutí potvrdí majitel telefonu.
                        if (c.appLock.authenticate(activity, if (want) "Zapnout zámek" else "Vypnout zámek")) c.appLock.setEnabled(want)
                    }
                }, enabled = lockAvailable)
            }

            Spacer(Modifier.height(24.dp)); HorizontalDivider(); Spacer(Modifier.height(16.dp))
            Text("AI asistenti (ChatGPT, Claude)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Osobní odkaz (MCP) dovolí asistentovi číst vaše seznamy a přidávat na ně. Vložte ho v ChatGPT na webu: " +
                    "Nastavení → Apps → Developer mode → Create (Authentication: No authentication). Odkaz nikomu neposílejte.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var mcpUrl by remember { mutableStateOf<String?>(null) }
            var mcpMsg by remember { mutableStateOf<String?>(null) }
            val clipboard = androidx.compose.ui.platform.LocalClipboard.current
            Row {
                OutlinedButton({
                    scope.launch {
                        try {
                            val u = c.auth.createMcpUrl()
                            mcpUrl = u
                            clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("ShopAIs MCP", u)))
                            mcpMsg = "Nový odkaz je zkopírovaný do schránky. Předchozí odkaz přestal platit."
                        } catch (e: Exception) { mcpMsg = e.toUserMessage() }
                    }
                }) { Text("Vytvořit odkaz pro ChatGPT") }
                Spacer(Modifier.width(8.dp))
                androidx.compose.material3.TextButton({
                    scope.launch { mcpMsg = try { c.auth.revokeMcp(); mcpUrl = null; "Přístup AI asistentů byl zrušen." } catch (e: Exception) { e.toUserMessage() } }
                }) { Text("Zrušit přístup") }
            }
            mcpUrl?.let { androidx.compose.foundation.text.selection.SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) } }
            mcpMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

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
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.TextButton({ confirmDelete = true }, Modifier.fillMaxWidth()) {
                Text("Smazat účet", color = MaterialTheme.colorScheme.error)
            }
            val uri = androidx.compose.ui.platform.LocalUriHandler.current
            androidx.compose.material3.TextButton({ uri.openUri(cz.splnsito.shopais.domain.AppInfo.PRIVACY_URL) }) { Text("Zásady ochrany osobních údajů") }
            Spacer(Modifier.height(16.dp))
            Wordmark(20.sp)
            Text("Verze ${BuildConfig.VERSION_NAME} · stabilní kanál", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            var updMsg by remember { mutableStateOf<String?>(null) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.TextButton({
                    scope.launch {
                        updMsg = c.updates.check(force = true)?.let { "K dispozici je verze ${it.version}." } ?: "Máte nejnovější verzi."
                    }
                }) { Text("Zkontrolovat aktualizace") }
                androidx.compose.material3.TextButton({ uri.openUri(cz.splnsito.shopais.update.UpdateChecker.STABLE_APK_URL) }) { Text("Stáhnout APK") }
            }
            updMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }

    if (confirmDelete) ConfirmDialog(
        "Smazat účet natrvalo?",
        "Smaže se váš profil a přihlašovací účet. Týmy, kde jste jediný člen, zaniknou i se seznamy. " +
            "Ve sdílených týmech zůstanou vámi přidané položky ostatním, ale bez vašeho jména. Akci nelze vrátit.",
        "Smazat účet", { confirmDelete = false },
    ) {
        confirmDelete = false
        scope.launch { message = try { c.auth.deleteAccount(); null } catch (e: Exception) { e.toUserMessage() } }
    }
    if (confirmLogout) ConfirmDialog(
        "Odhlásit se?", "Máte $pending neodeslaných změn. Po odhlášení se z telefonu smažou. Nejdřív se raději připojte k internetu.",
        "Přesto odhlásit", { confirmLogout = false },
    ) { confirmLogout = false; scope.launch { c.auth.signOut() } }
}
