package com.alhaq.amnishield.data.sync

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
    private val client = OkHttpClient()
    @Volatile private var ws: WebSocket? = null
    private val topic = "realtime:amnishield:$userId"
    private val running = AtomicBoolean(false)
    private val reconnecting = AtomicBoolean(false)
    private val ref = AtomicInteger(0)
    private val reconnectAttempts = AtomicInteger(0)

    fun start() {
        if (anonKey.isBlank() || accessToken.isBlank() || userId.isBlank()) return
        if (!running.compareAndSet(false, true)) return
        activeInstances.add(this)
        connect()
    }

    fun stop() {
        activeInstances.remove(this)
        running.set(false)
        reconnecting.set(false)
        reconnectAttempts.set(0)
        onConnected(false)
        runCatching { ws?.close(1000, null) }
        ws = null
        runCatching {
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    fun updateToken(token: String) {
        accessToken = token
        val w = ws ?: return
        runCatching {
            w.send(
                JSONObject()
                    .put("topic", topic)
                    .put("event", "access_token")
                    .put("payload", JSONObject().put("access_token", token))
                    .put("ref", ref.incrementAndGet().toString())
                    .toString(),
            )
        }
    }

    private fun connect() {
        if (!running.get()) return
        val req = Request.Builder().url("$baseWss?apikey=$anonKey&vsn=1.0.0").build()
        ws = client.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    reconnectAttempts.set(0)
                    onConnected(true)
                    join(webSocket)
                    startHeartbeat(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = runCatching { JSONObject(text).optString("event") }.getOrNull()
                    if (event == "postgres_changes") runCatching { onChange() }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onConnected(false)
                    reconnectLater()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onConnected(false)
                    reconnectLater()
                }
            },
        )
    }

    internal fun buildJoinPayloadJson(): String {
        val syncRecordsChange = JSONObject()
            .put("event", "*")
            .put("schema", "public")
            .put("table", "sync_records")
            .put("filter", "user_id=eq.$userId")
        val devicesChange = JSONObject()
            .put("event", "*")
            .put("schema", "public")
            .put("table", "devices")
            .put("filter", "owner_id=eq.$userId")
        val changes = JSONArray()
            .put(syncRecordsChange)
            .put(devicesChange)
        val payload = JSONObject()
            .put("config", JSONObject().put("postgres_changes", changes))
            .put("access_token", accessToken)
        return JSONObject()
            .put("topic", topic)
            .put("event", "phx_join")
            .put("payload", payload)
            .put("ref", ref.incrementAndGet().toString())
            .toString()
    }

    private fun join(webSocket: WebSocket) {
        webSocket.send(buildJoinPayloadJson())
    }

    private fun startHeartbeat(webSocket: WebSocket) {
        Thread {
            try {
                while (running.get() && ws === webSocket) {
                    Thread.sleep(25_000)
                    val ok = webSocket.send(
                        JSONObject()
                            .put("topic", "phoenix")
                            .put("event", "heartbeat")
                            .put("payload", JSONObject())
                            .put("ref", ref.incrementAndGet().toString())
                            .toString(),
                    )
                    if (!ok) break
                }
            } catch (_: InterruptedException) {
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true }.start()
    }

    internal fun computeBackoffDelayMs(attempt: Int): Long {
        val exp = (1L shl attempt.coerceIn(0, 5)) * 1_000L
        return exp.coerceAtMost(MAX_RECONNECT_DELAY_MS)
    }

    private fun reconnectLater() {
        if (!running.get()) return
        if (!reconnecting.compareAndSet(false, true)) return
        ws = null
        val attempt = reconnectAttempts.getAndIncrement()
        val delayMs = computeBackoffDelayMs(attempt)
        Thread {
            try {
                Thread.sleep(delayMs)
            } catch (_: InterruptedException) {
            }
            reconnecting.set(false)
            if (running.get()) connect()
        }.apply { isDaemon = true }.start()
    }

    companion object {
        private const val MAX_RECONNECT_DELAY_MS = 30_000L

        private val activeInstances: MutableSet<RealtimeClient> =
            Collections.newSetFromMap(ConcurrentHashMap<RealtimeClient, Boolean>())

        fun defaultWssUrl(): String {
            val base = SupabaseRest.BASE_URL.trimEnd('/')
            val wssBase = when {
                base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
                base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
                else -> base
            }
            return "$wssBase/realtime/v1/websocket"
        }

        fun disconnectAll() {
            val snapshot = synchronized(activeInstances) { activeInstances.toList() }
            for (client in snapshot) {
                runCatching { client.stop() }
            }
            activeInstances.clear()
        }

        fun getActiveClientCount(): Int = activeInstances.size
    }
}
