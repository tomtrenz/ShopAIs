package cz.splnsito.shopais.data.sync

import android.util.Log
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Realtime slouží jen jako „zvonek“: při jakékoli změně v tabulkách, ke kterým mám podle RLS
 * přístup, spustí běžnou synchronizaci. Data samotná se vždy čtou přes REST se stejnými
 * oprávněními. Když se nějaká zpráva ztratí (výpadek sítě), nic se nestane – další
 * synchronizace stav dorovná.
 */
@OptIn(FlowPreview::class)
class RealtimeSync(
    private val supabase: SupabaseClient,
    private val engine: SyncEngine,
    private val scope: CoroutineScope,
) {
    private var channel: RealtimeChannel? = null
    private var jobs = mutableListOf<Job>()
    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    fun start() {
        if (channel != null) return
        jobs += ticks.debounce(300).onEach { engine.syncNow() }.launchIn(scope)
        jobs += scope.launch {
            try {
                val ch = supabase.channel("shopais-sync")
                for (table in listOf("shopping_items", "shopping_lists", "team_members", "teams")) {
                    jobs += ch.postgresChangeFlow<PostgresAction>(schema = "public") { this.table = table }
                        .onEach { ticks.tryEmit(Unit) }
                        .launchIn(scope)
                }
                ch.subscribe()
                channel = ch
                ticks.tryEmit(Unit)
            } catch (e: Exception) {
                Log.w("RealtimeSync", "Realtime nedostupný", e)
            }
        }
    }

    fun stop() {
        val ch = channel
        channel = null
        jobs.forEach { it.cancel() }
        jobs.clear()
        if (ch != null) scope.launch {
            runCatching { supabase.realtime.removeChannel(ch) }
        }
    }
}
