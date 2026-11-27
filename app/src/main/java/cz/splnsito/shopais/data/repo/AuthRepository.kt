package cz.splnsito.shopais.data.repo

import cz.splnsito.shopais.data.local.AppDatabase
import cz.splnsito.shopais.data.remote.ProfileDto
import cz.splnsito.shopais.data.sync.SyncScheduler
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class AuthState { LOADING, SIGNED_OUT, SIGNED_IN }

sealed interface SignUpResult {
    data object SignedIn : SignUpResult
    /** Projekt má zapnuté potvrzení e-mailu – uživatel musí kliknout na odkaz. */
    data object ConfirmEmail : SignUpResult
}

class AuthRepository(
    private val supabase: SupabaseClient,
    private val db: AppDatabase,
    private val scheduler: SyncScheduler,
) {
    val authState: Flow<AuthState> = supabase.auth.sessionStatus.map {
        when (it) {
            is SessionStatus.Authenticated -> AuthState.SIGNED_IN
            is SessionStatus.NotAuthenticated -> AuthState.SIGNED_OUT
            is SessionStatus.Initializing -> AuthState.LOADING
            // Obnovení tokenu selhalo (typicky offline) – relace zůstává, aplikace funguje offline.
            is SessionStatus.RefreshFailure -> AuthState.SIGNED_IN
        }
    }

    val currentUserId: String? get() = supabase.auth.currentUserOrNull()?.id
    val currentEmail: String? get() = supabase.auth.currentUserOrNull()?.email

    suspend fun signIn(email: String, password: String) {
        supabase.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
    }

    suspend fun signUp(email: String, password: String, displayName: String): SignUpResult {
        supabase.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            data = buildJsonObject { put("display_name", displayName.trim()) }
        }
        return if (supabase.auth.currentSessionOrNull() != null) SignUpResult.SignedIn else SignUpResult.ConfirmEmail
    }

    /** Přihlášení (nebo registrace) Google účtem. Účet se stejným e-mailem Supabase propojí sám. */
    suspend fun signInWithGoogle(token: GoogleToken) {
        supabase.auth.signInWith(IDToken) {
            idToken = token.idToken
            provider = Google
            nonce = token.rawNonce
        }
    }

    /** Propojí přihlášený účet s Google účtem (pak lze vstupovat oběma způsoby). */
    suspend fun linkGoogle(token: GoogleToken) {
        supabase.auth.linkIdentityWithIdToken(Google, token.idToken) { nonce = token.rawNonce }
        supabase.auth.retrieveUserForCurrentSession(updateSession = true)
    }

    /** Seznam způsobů přihlášení účtu, např. ["email", "google"]. */
    suspend fun linkedProviders(): List<String> {
        val user = runCatching { supabase.auth.retrieveUserForCurrentSession(updateSession = true) }.getOrNull()
            ?: supabase.auth.currentUserOrNull()
        return user?.identities?.map { it.provider }.orEmpty()
    }

    /**
     * Trvale smaže účet na serveru (profil, členství; týmy bez dalších členů zaniknou)
     * a pak vyčistí telefon. Položky ve sdílených seznamech zůstanou týmu bez jména autora.
     */
    suspend fun deleteAccount() {
        supabase.postgrest.rpc("delete_my_account")
        signOut()
    }

    /** Osobní odkaz pro AI asistenty (MCP). Starý odkaz tím přestane platit. */
    suspend fun createMcpUrl(): String {
        val token = supabase.postgrest.rpc("create_mcp_token", buildJsonObject { put("p_label", "ChatGPT") }).data.trim('"')
        return "${cz.splnsito.shopais.BuildConfig.SUPABASE_URL}/functions/v1/shopais-mcp/$token"
    }

    suspend fun revokeMcp() { supabase.postgrest.rpc("revoke_mcp_tokens") }

    /** Odhlášení smaže i místní data, aby na sdíleném telefonu nezůstala data jiného účtu. */
    suspend fun signOut() {
        scheduler.cancelAll()
        runCatching { supabase.auth.signOut() }
        withContext(Dispatchers.IO) { db.clearAllTables() }
    }

    suspend fun loadProfile(): ProfileDto? {
        val id = currentUserId ?: return null
        return supabase.from("profiles").select { filter { eq("id", id) } }.decodeSingleOrNull<ProfileDto>()
    }

    suspend fun updateDisplayName(name: String) {
        val id = currentUserId ?: return
        supabase.from("profiles").update(buildJsonObject { put("display_name", name.trim()) }) {
            filter { eq("id", id) }
        }
    }
}
