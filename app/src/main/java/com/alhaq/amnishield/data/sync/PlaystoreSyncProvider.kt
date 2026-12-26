package com.alhaq.amnishield.data.sync

import android.content.Context
import android.util.Log
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class PlaystoreSyncProvider(private val context: Context) : SyncProvider {

    private val gson = Gson()
    private val rest by lazy { SupabaseRest() }
    private val savedPrefs by lazy { SavedPreferencesLoader(context) }

    private val _status = MutableStateFlow(SyncStatus())
    override val status: StateFlow<SyncStatus> get() = _status

    @Volatile
    private var realtimeClient: RealtimeClient? = null

    private fun openKeyStoreOrNull(): SecureKeyStore? = runCatching {
        SecureKeyStore(context)
    }.onFailure {
        Log.e(TAG, "SecureKeyStore unavailable; sync locked until re-authentication", it)
    }.getOrNull()

    override val isAvailable: Boolean
        get() = !savedPrefs.isStandaloneMode() && openKeyStoreOrNull()?.accessToken != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun startRealtime() {
        if (savedPrefs.isStandaloneMode()) {
            stopRealtime()
            return
        }
        scope.launch {
            val session = getOrRefreshSession() ?: return@launch
            val existing = realtimeClient
            if (existing != null) {
                existing.updateToken(session.accessToken)
                return@launch
            }
            val rt = RealtimeClient(
                userId = session.userId,
                accessToken = session.accessToken,
                onChange = { wake() }
            )
            realtimeClient = rt
            rt.start()
        }
    }

    fun stopRealtime() {
        realtimeClient?.stop()
        realtimeClient = null
    }

    override suspend fun refresh() {
        if (savedPrefs.isStandaloneMode()) {
            stopRealtime()
            return
        }
        val keys = openKeyStoreOrNull() ?: return
        val session = getOrRefreshSession() ?: return
        val dekB64 = keys.dekB64
        if (dekB64.isNullOrBlank()) {
            Log.w(TAG, "Skipping encrypted sync_records pull: vault DEK not unlocked")
            return
        }
        val dekBytes = runCatching { SyncCryptoEngine.decodeBase64(dekB64) }.getOrNull() ?: return

        _status.value = SyncStatus(isSyncing = true)
        try {
            val rows = rest.pull(session, keys.cursor)
            if (rows.isNotEmpty()) {
                val latest = rows.maxOf { it.updatedAt }
                keys.cursor = latest

                for (row in rows) {
                    val isPolicyRecord = (row.namespace == "amnishield_config" && row.recordKey == "rules") ||
                        row.namespace == "policy_v2"
                    if (isPolicyRecord && !row.deleted) {
                        if (!SyncCryptoEngine.isEncryptedEnvelope(row.ciphertext)) {
                            Log.w(TAG, "Ignoring unencrypted sync_records row ${row.namespace}/${row.recordKey}")
                            continue
                        }
                        try {
                            val rawJson = SyncCryptoEngine.decryptRecord(
                                envelope = row.ciphertext,
                                dek = dekBytes,
                                userId = session.userId,
                                recordKey = row.recordKey
                            )
                            val jsonObj = gson.fromJson(rawJson, JsonObject::class.java)
                            if (jsonObj != null) {
                                PolicySyncManager.applyPolicyPayload(context, jsonObj, PolicySyncManager.ApplyMode.MERGE)
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to decrypt/apply sync record ${row.recordKey}", e)
                        }
                    }
                }
            }
            _status.value = SyncStatus(isSyncing = false, lastSyncTime = System.currentTimeMillis())
        } catch (e: Exception) {
            Log.e(TAG, "Sync refresh error", e)
            _status.value = SyncStatus(isSyncing = false, error = e.message)
        }
    }

    override suspend fun pushNow() {
        if (savedPrefs.isStandaloneMode()) {
            stopRealtime()
            return
        }
        val keys = openKeyStoreOrNull() ?: return
        val session = getOrRefreshSession() ?: return
        val dekB64 = keys.dekB64
        if (dekB64.isNullOrBlank()) {
            Log.w(TAG, "Refusing cleartext push: E2EE vault DEK is not unlocked")
            _status.value = SyncStatus(isSyncing = false, error = "Unlock sync vault to push encrypted rules.")
            return
        }
        val dekBytes = runCatching { SyncCryptoEngine.decodeBase64(dekB64) }.getOrNull() ?: return

        _status.value = SyncStatus(isSyncing = true)
        try {
            val configObj = PolicySyncManager.exportLocalPolicyPayload(context)
            val rulesJson = configObj.toString()
            val encryptedDefault = SyncCryptoEngine.encryptRecord(
                plaintextJson = rulesJson,
                dek = dekBytes,
                userId = session.userId,
                recordKey = "default"
            )
            rest.upsertRecord(
                session = session,
                namespace = "policy_v2",
                recordKey = "default",
                deviceId = keys.deviceId,
                ciphertextB64 = encryptedDefault,
                version = System.currentTimeMillis()
            )
            _status.value = SyncStatus(isSyncing = false, lastSyncTime = System.currentTimeMillis())
        } catch (e: Exception) {
            Log.e(TAG, "Encrypted sync push error", e)
            _status.value = SyncStatus(isSyncing = false, error = e.message)
        }
    }

    override fun wake() {
        scope.launch {
            PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
        }
    }

    fun onFcmToken(token: String) {
        val keys = openKeyStoreOrNull() ?: return
        keys.fcmToken = token
        scope.launch {
            val session = getOrRefreshSession() ?: return@launch
            runCatching {
                rest.upsertDevice(session, keys.deviceId, "android", keys.deviceName, token)
            }.onFailure {
                Log.w(TAG, "Failed to update FCM token", it)
            }
        }
    }

    private suspend fun getOrRefreshSession(): SupabaseRest.Session? {
        return PolicySyncManager.resolveActiveSession(context, rest)
    }

    companion object {
        private const val TAG = "PlaystoreSyncProvider"
    }
}
