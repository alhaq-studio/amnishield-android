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

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val savedPrefs = SavedPreferencesLoader(applicationContext)
        if (savedPrefs.isStandaloneMode()) {
            cancel(applicationContext)
            RealtimeClient.disconnectAll()
            return Result.success()
        }

        return try {
            // Single deduplicated sync cycle: resolves/refreshes session once via PolicySyncManager mutex
            val pullSummary = PolicySyncManager.syncNow(applicationContext, PolicySyncManager.ApplyMode.MERGE)
            val pushed = PolicySyncManager.pushLocalPolicyToCloud(
                context = applicationContext,
                mergeRemoteBeforePush = false
            )
            if (pullSummary.success || pushed) {
                Result.success()
            } else {
                Log.d(TAG, "SyncWorker cycle completed with no remote changes: ${pullSummary.message}")
                Result.success()
            }
        } catch (e: Exception) {
            Log.w(TAG, "SyncWorker failed, scheduling retry", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "SyncWorker"
        private const val NAME = "amnishield_sync"

        fun cancel(context: Context) {
            runCatching {
                val appContext = runCatching { context.applicationContext }.getOrNull() ?: context
                if (WorkManager.isInitialized()) {
                    WorkManager.getInstance(appContext).cancelUniqueWork(NAME)
                }
            }
        }

        fun schedule(context: Context) {
            val appContext = runCatching { context.applicationContext }.getOrNull() ?: context
            val savedPrefs = SavedPreferencesLoader(appContext)
            if (savedPrefs.isStandaloneMode()) {
                cancel(appContext)
                return
            }
            if (!WorkManager.isInitialized()) {
                WorkManager.initialize(appContext, Configuration.Builder().build())
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(appContext)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
