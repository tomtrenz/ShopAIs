package cz.splnsito.shopais

import android.content.Context
import cz.splnsito.shopais.data.local.AppDatabase
import cz.splnsito.shopais.data.remote.SupabaseProvider
import cz.splnsito.shopais.data.repo.AuthRepository
import cz.splnsito.shopais.data.repo.ShoppingRepository
import cz.splnsito.shopais.data.repo.TeamRepository
import cz.splnsito.shopais.data.sync.RealtimeSync
import cz.splnsito.shopais.data.sync.SyncEngine
import cz.splnsito.shopais.data.sync.SyncScheduler
import cz.splnsito.shopais.security.AppLock
import cz.splnsito.shopais.external.ExternalAdd
import cz.splnsito.shopais.update.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import io.github.jan.supabase.auth.auth

/** Jednoduché ruční propojení závislostí (bez DI frameworku – pro tuto velikost stačí). */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val supabase = SupabaseProvider.create()
    val db = AppDatabase.create(context)
    val scheduler = SyncScheduler(context)
    val syncEngine = SyncEngine(supabase, db)
    val realtime = RealtimeSync(supabase, syncEngine, appScope)
    val auth = AuthRepository(supabase, db, scheduler)
    val teams = TeamRepository(supabase, db, syncEngine)
    val appLock = AppLock(context)
    val shopping = ShoppingRepository(db, scheduler) { auth.currentUserId }
    val externalAdd = ExternalAdd(context, db, shopping) {
        supabase.auth.awaitInitialization()
        auth.currentUserId != null
    }
    val updates = UpdateChecker(context)
}
