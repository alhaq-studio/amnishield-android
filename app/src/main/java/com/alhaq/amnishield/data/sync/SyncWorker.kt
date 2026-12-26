package com.alhaq.amnishield.data.sync

import android.content.Context
import android.util.Log
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (SavedPreferencesLoader(applicationContext).isStandaloneMode()) {
            teardownSyncInfrastructure(applicationContext)
            return Result.success()
        }
        return runSyncCycle()
    }

    private suspend fun runSyncCycle(): Result = try {
        val pullResult = PolicySyncManager.syncNow(
            context = applicationContext,
            mode = PolicySyncManager.ApplyMode.MERGE,
        )
        val pushed = PolicySyncManager.pushLocalPolicyToCloud(
            context = applicationContext,
            mergeRemoteBeforePush = false,
        )
        if (!pullResult.success && !pushed) {
            Log.d(TAG, "Periodic sync finished without remote updates: ${pullResult.message}")
        }
        Result.success()
    } catch (err: Exception) {
        Log.w(TAG, "Periodic sync error; deferring to WorkManager retry", err)
        Result.retry()
    }

    companion object {
        private const val TAG = "SyncWorker"
        private const val UNIQUE_WORK_NAME = "amnishield_sync"
        private const val INTERVAL_MINUTES = 15L

        private fun resolveAppContext(context: Context): Context =
            runCatching { context.applicationContext }.getOrNull() ?: context

        private fun teardownSyncInfrastructure(context: Context) {
            cancel(context)
            RealtimeClient.disconnectAll()
        }

        fun cancel(context: Context) {
            val appCtx = resolveAppContext(context)
            runCatching {
                if (WorkManager.isInitialized()) {
                    WorkManager.getInstance(appCtx).cancelUniqueWork(UNIQUE_WORK_NAME)
                }
            }
        }

        fun schedule(context: Context) {
            val appCtx = resolveAppContext(context)
            if (SavedPreferencesLoader(appCtx).isStandaloneMode()) {
                cancel(appCtx)
                return
            }
            if (!WorkManager.isInitialized()) {
                WorkManager.initialize(appCtx, Configuration.Builder().build())
            }
            val networkConstraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodicRequest = PeriodicWorkRequestBuilder<SyncWorker>(
                INTERVAL_MINUTES,
                TimeUnit.MINUTES,
            )
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicRequest,
            )
        }
    }
}
