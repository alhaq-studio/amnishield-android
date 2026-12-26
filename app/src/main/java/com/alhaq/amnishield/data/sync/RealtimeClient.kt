package com.alhaq.amnishield.data.sync

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

class RealtimeClient(
    private val userId: String,
    @Volatile private var accessToken: String,
    private val onChange: () -> Unit,
    private val onConnected: (Boolean) -> Unit = {},
    private val anonKey: String = SupabaseRest.ANON_KEY,
    private val baseWss: String = defaultWssUrl(),
) {
    private val httpClient = OkHttpClient()
    private val activeSocket = AtomicReference<WebSocket?>(null)
    private val channelTopic = "realtime:amnishield:$userId"
    private val isActive = AtomicBoolean(false)
    private val messageCounter = AtomicInteger(0)
    private val retryCount = AtomicInteger(0)
    private val schedulerLock = Any()

    @Volatile
    private var scheduler: ScheduledExecutorService? = null

    @Volatile
    private var heartbeatTask: ScheduledFuture<*>? = null

    @Volatile
    private var reconnectTask: ScheduledFuture<*>? = null

    fun start() {
        if (!hasRequiredCredentials()) return
        if (!isActive.compareAndSet(false, true)) return
        registry[this] = true
        ensureScheduler()
        openSocket()
    }

    fun stop() {
        registry.remove(this)
        isActive.set(false)
        retryCount.set(0)
        cancelScheduledTasks(shutdownPool = true)
        onConnected(false)
        val socket = activeSocket.getAndSet(null)
        runCatching { socket?.close(CLOSE_NORMAL, null) }
        runCatching {
            httpClient.dispatcher.cancelAll()
            httpClient.dispatcher.executorService.shutdown()
            httpClient.connectionPool.evictAll()
        }
    }

    fun updateToken(token: String) {
        accessToken = token
        val socket = activeSocket.get() ?: return
        val payload = JSONObject().put("access_token", token)
        runCatching { transmitFrame(socket, channelTopic, EVENT_ACCESS_TOKEN, payload) }
    }

    internal fun buildJoinPayloadJson(): String {
        val filters = listOf(
            TableSubscription(table = "sync_records", filterColumn = "user_id"),
            TableSubscription(table = "devices", filterColumn = "owner_id"),
        )
        val changeSpecs = JSONArray()
        for (spec in filters) {
            changeSpecs.put(
                JSONObject()
                    .put("event", "*")
                    .put("schema", "public")
                    .put("table", spec.table)
                    .put("filter", "${spec.filterColumn}=eq.$userId"),
            )
        }
        val body = JSONObject()
            .put("config", JSONObject().put("postgres_changes", changeSpecs))
            .put("access_token", accessToken)
        return encodeFrame(channelTopic, EVENT_JOIN, body)
    }

    internal fun computeBackoffDelayMs(attempt: Int): Long {
        val exponent = attempt.coerceIn(0, MAX_BACKOFF_EXPONENT)
        val rawDelay = BASE_RECONNECT_DELAY_MS shl exponent
        return rawDelay.coerceAtMost(MAX_RECONNECT_DELAY_MS)
    }

    private fun hasRequiredCredentials(): Boolean =
        anonKey.isNotBlank() && accessToken.isNotBlank() && userId.isNotBlank()

    private fun ensureScheduler(): ScheduledExecutorService = synchronized(schedulerLock) {
        val existing = scheduler
        if (existing != null && !existing.isShutdown) {
            existing
        } else {
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "amnishield-realtime-timer").apply { isDaemon = true }
            }.also { scheduler = it }
        }
    }

    private fun cancelScheduledTasks(shutdownPool: Boolean) {
        synchronized(schedulerLock) {
            heartbeatTask?.cancel(false)
            heartbeatTask = null
            reconnectTask?.cancel(false)
            reconnectTask = null
            if (shutdownPool) {
                scheduler?.shutdownNow()
                scheduler = null
            }
        }
    }

    private fun openSocket() {
        if (!isActive.get()) return
        val endpoint = "$baseWss?apikey=$anonKey&vsn=1.0.0"
        val request = Request.Builder().url(endpoint).build()
        val socket = httpClient.newWebSocket(request, ChannelSocketCallback())
        activeSocket.set(socket)
    }

    private fun scheduleHeartbeat(socket: WebSocket) {
        if (!isActive.get()) return
        val executor = ensureScheduler()
        synchronized(schedulerLock) {
            heartbeatTask?.cancel(false)
            heartbeatTask = runCatching {
                executor.scheduleAtFixedRate(
                    {
                        if (!isActive.get() || activeSocket.get() !== socket) {
                            cancelHeartbeatOnly()
                            return@scheduleAtFixedRate
                        }
                        val sent = runCatching {
                            transmitFrame(socket, TOPIC_HEARTBEAT, EVENT_HEARTBEAT, JSONObject())
                        }.getOrDefault(false)
                        if (!sent) {
                            cancelHeartbeatOnly()
                        }
                    },
                    HEARTBEAT_INTERVAL_MS,
                    HEARTBEAT_INTERVAL_MS,
                    TimeUnit.MILLISECONDS,
                )
            }.getOrNull()
        }
    }

    private fun cancelHeartbeatOnly() {
        synchronized(schedulerLock) {
            heartbeatTask?.cancel(false)
            heartbeatTask = null
        }
    }

    private fun scheduleReconnect(failedSocket: WebSocket) {
        activeSocket.compareAndSet(failedSocket, null)
        cancelHeartbeatOnly()
        if (!isActive.get()) return
        val executor = ensureScheduler()
        synchronized(schedulerLock) {
            val pending = reconnectTask
            if (pending != null && !pending.isDone) return
            val delayMs = computeBackoffDelayMs(retryCount.getAndIncrement())
            reconnectTask = runCatching {
                executor.schedule(
                    {
                        synchronized(schedulerLock) { reconnectTask = null }
                        if (isActive.get()) openSocket()
                    },
                    delayMs,
                    TimeUnit.MILLISECONDS,
                )
            }.getOrNull()
        }
    }

    private fun encodeFrame(topic: String, event: String, payload: JSONObject): String =
        JSONObject()
            .put("topic", topic)
            .put("event", event)
            .put("payload", payload)
            .put("ref", messageCounter.incrementAndGet().toString())
            .toString()

    private fun transmitFrame(
        socket: WebSocket,
        topic: String,
        event: String,
        payload: JSONObject,
    ): Boolean = socket.send(encodeFrame(topic, event, payload))

    private inner class ChannelSocketCallback : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!isActive.get()) {
                runCatching { webSocket.close(CLOSE_NORMAL, null) }
                return
            }
            retryCount.set(0)
            onConnected(true)
            webSocket.send(buildJoinPayloadJson())
            scheduleHeartbeat(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val eventType = runCatching { JSONObject(text).optString("event") }.getOrNull()
            if (eventType == EVENT_DB_CHANGE) {
                runCatching { onChange() }
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            onConnected(false)
            scheduleReconnect(webSocket)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            onConnected(false)
            scheduleReconnect(webSocket)
        }
    }

    private data class TableSubscription(val table: String, val filterColumn: String)

    companion object {
        private const val CLOSE_NORMAL = 1000
        private const val BASE_RECONNECT_DELAY_MS = 1_000L
        private const val MAX_RECONNECT_DELAY_MS = 30_000L
        private const val MAX_BACKOFF_EXPONENT = 5
        private const val HEARTBEAT_INTERVAL_MS = 25_000L

        private const val TOPIC_HEARTBEAT = "phoenix"
        private const val EVENT_JOIN = "phx_join"
        private const val EVENT_HEARTBEAT = "heartbeat"
        private const val EVENT_ACCESS_TOKEN = "access_token"
        private const val EVENT_DB_CHANGE = "postgres_changes"

        private val registry = ConcurrentHashMap<RealtimeClient, Boolean>()

        fun defaultWssUrl(): String {
            val normalized = SupabaseRest.BASE_URL.trimEnd('/')
            val socketOrigin = when {
                normalized.startsWith("https://") -> "wss://" + normalized.removePrefix("https://")
                normalized.startsWith("http://") -> "ws://" + normalized.removePrefix("http://")
                else -> normalized
            }
            return "$socketOrigin/realtime/v1/websocket"
        }

        fun disconnectAll() {
            val currentClients = registry.keys.toList()
            for (instance in currentClients) {
                runCatching { instance.stop() }
            }
            registry.clear()
        }

        fun getActiveClientCount(): Int = registry.size
    }
}
