package cz.splnsito.shopais.data.repo

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import cz.splnsito.shopais.BuildConfig
import java.security.MessageDigest
import java.security.SecureRandom

/** ID token z Google účtu v telefonu + náhodná nonce (chrání proti přehrání tokenu). */
data class GoogleToken(val idToken: String, val rawNonce: String)

class GoogleSignInCancelled : Exception("Přihlášení přes Google bylo zrušeno.")

/**
 * Přihlášení přes Google pomocí Credential Manageru (systémový výběr účtu, bez prohlížeče).
 * Supabase ověří podpis tokenu, jeho adresáta (web client ID) a hash nonce.
 */
object GoogleSignIn {
    val isConfigured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.endsWith(".apps.googleusercontent.com")

    /** [activityContext] musí být Activity – systém nad ní zobrazí výběr účtu. */
    suspend fun requestIdToken(activityContext: Context): GoogleToken {
        val rawNonce = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val hashedNonce = MessageDigest.getInstance("SHA-256").digest(rawNonce.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setNonce(hashedNonce)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = try {
            CredentialManager.create(activityContext).getCredential(activityContext, request)
        } catch (e: GetCredentialCancellationException) {
            throw GoogleSignInCancelled()
        } catch (e: NoCredentialException) {
            throw IllegalStateException("V telefonu není přihlášený žádný Google účet.")
        }
        val credential = result.credential
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleToken(GoogleIdTokenCredential.createFrom(credential.data).idToken, rawNonce)
        }
        throw IllegalStateException("Google nevrátil přihlašovací údaje.")
    }
}
