package cz.splnsito.shopais

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import cz.splnsito.shopais.domain.AppInfo
import cz.splnsito.shopais.ui.navigation.AppRoot
import cz.splnsito.shopais.ui.theme.ShopAIsTheme

class MainActivity : FragmentActivity() {
    private val pendingJoinCode = mutableStateOf<String?>(null)
    private val container get() = (application as ShopAIsApp).container

    /** Hlasové zadání (zkratka „Přidat hlasem“) – rozpoznávání řeči zajišťuje systém Android. */
    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) addExternal(text, null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val container = (application as ShopAIsApp).container
        setContent {
            ShopAIsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppRoot(container, pendingJoinCode.value) { pendingJoinCode.value = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * shopais://join/KOD        → předvyplní dialog „Připojit se k týmu“
     * shopais://add?text=…&list=… → přidá položky (Tasker, NFC, automatizace)
     * Sdílený text (Sdílet → ShopAIs) → přidá položky
     * Zkratka „Přidat hlasem“    → hlasové zadání
     */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            ACTION_VOICE_ADD -> { startVoiceInput(); return }
            Intent.ACTION_SEND -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let { addExternal(it, null) }
                return
            }
        }
        val uri = intent.data ?: return
        if (uri.scheme != AppInfo.INVITE_SCHEME) return
        when (uri.host) {
            "join" -> uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { pendingJoinCode.value = it }
            "add" -> (uri.getQueryParameter("text") ?: uri.getQueryParameter("item"))
                ?.let { addExternal(it, uri.getQueryParameter("list")) }
        }
    }

    fun startVoiceInput() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "cs-CZ")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Co přidat? Např. „brambory dvě kila a mléko“")
        try { speech.launch(i) } catch (_: Exception) {
            Toast.makeText(this, "Telefon nemá rozpoznávání řeči.", Toast.LENGTH_LONG).show()
        }
    }

    private fun addExternal(text: String, list: String?) {
        lifecycleScope.launch {
            val msg = try {
                container.externalAdd.add(text, list)
            } catch (e: Throwable) {
                android.util.Log.e("ShopAIs", "Přidání zvenku selhalo", e)
                "Položky se nepodařilo přidat."
            }
            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val ACTION_VOICE_ADD = "cz.splnsito.shopais.action.VOICE_ADD"
    }
}
