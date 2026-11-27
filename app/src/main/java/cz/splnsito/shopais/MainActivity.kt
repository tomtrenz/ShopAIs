package cz.splnsito.shopais

import android.content.Intent
import android.os.Bundle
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

    /** shopais://join/KOD → předvyplní dialog „Připojit se k týmu“. */
    private fun handleIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == AppInfo.INVITE_SCHEME && uri.host == "join") {
            uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { pendingJoinCode.value = it }
        }
    }
}
