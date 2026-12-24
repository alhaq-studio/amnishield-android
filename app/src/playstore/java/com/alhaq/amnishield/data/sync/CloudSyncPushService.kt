package com.alhaq.amnishield.data.sync

import android.util.Log
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Play Store flavor push-wake entrypoint for optional E2EE cloud sync.
 * Ignores pushes when the device is in offline standalone mode.
 */
class CloudSyncPushService : FirebaseMessagingService() {

    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(message: RemoteMessage) {
        if (SavedPreferencesLoader(applicationContext).isStandaloneMode()) {
            Log.d(TAG, "Ignoring cloud sync push in standalone mode")
            return
        }
        val eventType = message.data["type"] ?: message.data["event"] ?: "wake"
        Log.d(TAG, "Received cloud sync signal: $eventType")
        SyncGateway.init(applicationContext)
        val activeProvider = SyncGateway.provider
        if (!activeProvider.isAvailable) return

        val playstoreProvider = activeProvider as? PlaystoreSyncProvider
        if (playstoreProvider != null) {
            playstoreProvider.wake()
        } else {
            workerScope.launch {
                runCatching { activeProvider.refresh() }
                    .onFailure { Log.w(TAG, "Cloud sync wake refresh failed", it) }
            }
        }
    }

    override fun onNewToken(token: String) {
        if (token.isBlank()) return
        if (SavedPreferencesLoader(applicationContext).isStandaloneMode()) return
        SyncGateway.init(applicationContext)
        (SyncGateway.provider as? PlaystoreSyncProvider)?.onFcmToken(token)
    }

    companion object {
        private const val TAG = "CloudSyncPushService"
    }
}
