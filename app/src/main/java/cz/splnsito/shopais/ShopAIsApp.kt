package cz.splnsito.shopais

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import cz.splnsito.shopais.data.repo.AuthState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class ShopAIsApp : Application() {
    lateinit var container: AppContainer
        private set

    private var foreground = false
    private var signedIn = false

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // Realtime běží jen v popředí a s přihlášeným uživatelem; na pozadí stačí WorkManager.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { foreground = true; container.appLock.onAppForeground(); updateRealtime() }
            override fun onStop(owner: LifecycleOwner) { foreground = false; container.appLock.onAppBackground(); updateRealtime() }
        })
        // Sledování připojení: okamžitá lišta „Offline“ a synchronizace hned po návratu sítě.
        val cm = getSystemService(ConnectivityManager::class.java)
        container.syncEngine.setNetworkAvailable(
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        )
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val wasOffline = container.syncEngine.state.value.offline
                container.syncEngine.setNetworkAvailable(online)
                if (online && wasOffline && signedIn) container.scheduler.requestSync()
            }
            override fun onLost(network: Network) = container.syncEngine.setNetworkAvailable(false)
        })

        container.auth.authState.distinctUntilChanged().onEach {
            signedIn = it == AuthState.SIGNED_IN
            if (signedIn) {
                container.scheduler.schedulePeriodic()
                container.scheduler.requestSync()
            }
            updateRealtime()
        }.launchIn(container.appScope)
    }

    private fun updateRealtime() {
        if (foreground && signedIn) container.realtime.start() else container.realtime.stop()
    }
}
