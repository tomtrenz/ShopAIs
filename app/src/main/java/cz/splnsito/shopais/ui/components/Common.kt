package cz.splnsito.shopais.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import cz.splnsito.shopais.R
import cz.splnsito.shopais.ui.theme.Brand
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.exceptions.RestException
import cz.splnsito.shopais.data.sync.isNetworkError

@Composable
fun LogoMark(size: Dp = 72.dp) {
    Image(painterResource(R.drawable.logo_mark), contentDescription = null, modifier = Modifier.size(size))
}

/** Nápis ShopAIs s jemně zvýrazněným „AI“. */
@Composable
fun Wordmark(fontSize: TextUnit = 34.sp) {
    val dark = MaterialTheme.colorScheme.primary
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = dark)) { append("Shop") }
            withStyle(SpanStyle(color = Brand.Green)) { append("AI") }
            withStyle(SpanStyle(color = dark)) { append("s") }
        },
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    )
}

@Composable
fun EmptyState(emoji: String, title: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(88.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(emoji, fontSize = 40.sp) }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Malý pruh se stavem synchronizace (offline / neodeslané změny). */
@Composable
fun SyncBanner(offline: Boolean, pending: Int) {
    if (!offline && pending == 0) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (offline) Icons.Default.CloudOff else Icons.Default.CloudUpload, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(8.dp))
            Text(
                when {
                    offline && pending > 0 -> "Offline · $pending ${changesWord(pending)} čeká na odeslání"
                    offline -> "Offline · zobrazuji uložená data"
                    else -> "Odesílám $pending ${changesWord(pending)}…"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun changesWord(n: Int) = when { n == 1 -> "změna"; n in 2..4 -> "změny"; else -> "změn" }

/** Převod chyb na srozumitelné české hlášky. */
fun Throwable.toUserMessage(): String {
    if (isNetworkError()) return "Nejste připojeni k internetu. Zkuste to prosím znovu."
    val msg = (this as? AuthRestException)?.errorDescription ?: (this as? RestException)?.error ?: message ?: ""
    return when {
        msg.contains("Invalid login credentials", true) -> "Nesprávný e-mail nebo heslo."
        msg.contains("already registered", true) || msg.contains("already been registered", true) -> "Tento e-mail už je zaregistrovaný."
        msg.contains("Password should be", true) -> "Heslo musí mít alespoň 8 znaků."
        msg.contains("Email not confirmed", true) -> "E-mail zatím není potvrzený."
        msg.contains("invalid format", true) || msg.contains("validate email", true) -> "Zadejte platný e-mail."
        msg.contains("rate limit", true) -> "Příliš mnoho pokusů. Zkuste to za chvíli."
        msg.contains("INVITE_INVALID") -> "Kód pozvánky je neplatný nebo vypršel."
        msg.contains("identity_already_exists", true) || msg.contains("already linked", true) -> "Tento Google účet už patří jinému účtu v aplikaci."
        msg.contains("manual_linking_disabled", true) -> "Propojování účtů je na serveru vypnuté."
        msg.contains("LAST_ADMIN") -> "Tým musí mít alespoň jednoho správce. Nejdřív jmenujte jiného správce."
        msg.contains("NOT_ADMIN") || msg.contains("42501") || msg.contains("permission", true) -> "Na tuto akci nemáte oprávnění."
        msg.isBlank() -> "Něco se nepovedlo."
        else -> "Něco se nepovedlo: $msg"
    }
}

/** Továrna pro ViewModely bez DI frameworku. */
inline fun <reified VM : ViewModel> viewModelFactory(crossinline create: () -> VM) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T = create() as T
}
