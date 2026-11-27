package cz.splnsito.shopais.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.splnsito.shopais.ShopAIsApp
import java.util.concurrent.TimeUnit

/** Synchronizace na pozadí – spustí se, jakmile je k dispozici internet, a při chybě se opakuje. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as ShopAIsApp).container
        return when (container.syncEngine.syncNow()) {
            SyncResult.SUCCESS, SyncResult.NOT_SIGNED_IN -> Result.success()
            SyncResult.RETRY -> if (runAttemptCount < 20) Result.retry() else Result.failure()
        }
    }
}

class SyncScheduler(private val context: Context) {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Volá se po každé místní změně. APPEND_OR_REPLACE zaručí, že změna během běhu nepropadne. */
    fun requestSync() {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Pojistka: občasné dorovnání, i když aplikace neběží. */
    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancelAll() {
        WorkManager.getInstance(context).cancelUniqueWork(ONE_TIME)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    private companion object {
        const val ONE_TIME = "shopais-sync"
        const val PERIODIC = "shopais-sync-periodic"
    }
}
