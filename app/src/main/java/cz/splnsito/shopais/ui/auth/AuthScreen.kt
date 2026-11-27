package cz.splnsito.shopais.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import cz.splnsito.shopais.data.repo.GoogleSignIn
import cz.splnsito.shopais.data.repo.GoogleSignInCancelled
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.splnsito.shopais.data.remote.SupabaseProvider
import cz.splnsito.shopais.data.repo.AuthRepository
import cz.splnsito.shopais.data.repo.SignUpResult
import cz.splnsito.shopais.ui.components.LogoMark
import cz.splnsito.shopais.ui.components.Wordmark
import cz.splnsito.shopais.ui.components.toUserMessage
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(auth: AuthRepository) {
    var register by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun google() {
        error = null; info = null
        busy = true
        scope.launch {
            try {
                auth.signInWithGoogle(GoogleSignIn.requestIdToken(context))
            } catch (_: GoogleSignInCancelled) {
            } catch (e: Exception) {
                error = e.toUserMessage()
            } finally { busy = false }
        }
    }

    fun submit() {
        error = null; info = null
        when {
            !SupabaseProvider.isConfigured -> { error = "Aplikace nemá nastavený server (SUPABASE_URL v local.properties)."; return }
            !email.contains('@') -> { error = "Zadejte platný e-mail."; return }
            password.length < 8 -> { error = "Heslo musí mít alespoň 8 znaků."; return }
            register && name.isBlank() -> { error = "Zadejte své jméno – uvidí ho ostatní v týmu."; return }
        }
        busy = true
        scope.launch {
            try {
                if (register) {
                    if (auth.signUp(email, password, name) == SignUpResult.ConfirmEmail) {
                        info = "Poslali jsme vám potvrzovací e-mail. Po potvrzení se přihlaste."
                        register = false
                    }
                } else auth.signIn(email, password)
            } catch (e: Exception) {
                error = e.toUserMessage()
            } finally { busy = false }
        }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(32.dp))
        LogoMark(96.dp)
        Spacer(Modifier.height(12.dp))
        Wordmark(40.sp)
        Text("Společné nákupy pro celou rodinu", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(!register, { register = false; error = null }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Přihlášení") }
            SegmentedButton(register, { register = true; error = null }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Registrace") }
        }
        Spacer(Modifier.height(16.dp))
        if (register) {
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Jméno nebo přezdívka") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            email, { email = it }, Modifier.fillMaxWidth(), label = { Text("E-mail") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Heslo (min. 8 znaků)") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        )
        error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
        info?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(20.dp))
        Button(::submit, Modifier.fillMaxWidth().height(52.dp), enabled = !busy) {
            if (busy) CircularProgressIndicator(Modifier.height(22.dp), strokeWidth = 2.dp)
            else Text(if (register) "Vytvořit účet" else "Přihlásit se")
        }
        if (GoogleSignIn.isConfigured) {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f))
                Text("  nebo  ", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.weight(1f))
            }
            Spacer(Modifier.height(20.dp))
            OutlinedButton(::google, Modifier.fillMaxWidth().height(52.dp), enabled = !busy) {
                GoogleG()
                Spacer(Modifier.width(10.dp))
                Text("Pokračovat přes Google")
            }
        }
        Spacer(Modifier.height(24.dp))
        val uri = androidx.compose.ui.platform.LocalUriHandler.current
        androidx.compose.material3.TextButton({ uri.openUri(cz.splnsito.shopais.domain.AppInfo.PRIVACY_URL) }) {
            Text("Zásady ochrany osobních údajů", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Jednoduchý symbol „G“ (bez obrázků třetích stran). */
@Composable
fun GoogleG() {
    Surface(shape = CircleShape, color = Color.White, modifier = Modifier.size(22.dp), shadowElevation = 1.dp) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Text("G", color = Color(0xFF4285F4), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}
