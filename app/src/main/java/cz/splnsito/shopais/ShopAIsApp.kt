package cz.splnsito.shopais

import android.app.Application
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
            override fun onStart(owner: LifecycleOwner) { foreground = true; updateRealtime() }
            override fun onStop(owner: LifecycleOwner) { foreground = false; updateRealtime() }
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
