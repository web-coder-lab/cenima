package com.family.cinema

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Socket
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class Member(
    val id: Int,
    val name: String,
    val dp: String?,
    val seat: Int,
    val micOn: Boolean = false,
    val online: Boolean = false
)

data class Playback(
    val url: String?,
    val type: String?,
    val position: Double,
    val rate: Float,
    val playing: Boolean,
    val receivedAt: Long,
    val countdownMs: Long = 0L,
    val subId: Long? = null,
    val videoId: String? = null,
    val atServerMs: Long = 0L,
    val serverTimeMs: Long = 0L,
    val revision: Long = 0L,
    val stopped: Boolean = false
)

data class Message(val id: Int, val name: String, val text: String, val at: Long)

class Net(context: Context) {
    private val prefs = context.getSharedPreferences("cenima", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
    private val main = Handler(Looper.getMainLooper())
    private val base = BuildConfig.SERVER_URL.trim().trimEnd('/')
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var socket: Socket? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { main.post { internetAvailable = hasInternet() } }
        override fun onLost(network: Network) { main.post { internetAvailable = hasInternet() } }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            main.post { internetAvailable = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        }
    }
    private var networkMonitorStarted = false
    private var requestedSubtitleId: Long? = null

    val serverConfigured: Boolean get() = runCatching {
        val uri = URI.create(base)
        uri.scheme == "https" && !uri.host.isNullOrBlank()
    }.getOrDefault(false)
    var internetAvailable by mutableStateOf(hasInternet())
        private set

    private fun hasInternet(): Boolean = runCatching {
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    fun startNetworkMonitor() {
        if (networkMonitorStarted) return
        networkMonitorStarted = true
        runCatching {
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                networkCallback
            )
        }
        internetAvailable = hasInternet()
    }

    fun stopNetworkMonitor() {
        if (!networkMonitorStarted) return
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
        networkMonitorStarted = false
    }
    val configurationError: String?
        get() = if (serverConfigured) null else "This app build has no valid HTTPS server URL. Set SERVER_URL and rebuild the Android app."

    var token by mutableStateOf(prefs.getString("token", null))
        private set
    var members by mutableStateOf(listOf<Member>())
        private set
    var playback by mutableStateOf<Playback?>(null)
        private set
    var messages by mutableStateOf(listOf<Message>())
        private set
    var reactions by mutableStateOf(listOf(0, 0, 0, 0))
        private set
    var burst by mutableStateOf(Pair(0, 0L))
        private set
    var connected by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var toast by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    var subtitleVtt by mutableStateOf<String?>(null)
        private set
    var subtitleLoading by mutableStateOf(false)
        private set

    val link: Socket? get() = socket
    var micOn by mutableStateOf(false)
    var speaking by mutableStateOf(setOf<Int>())
    var localSpeaking by mutableStateOf(false)
    val volumes = androidx.compose.runtime.mutableStateMapOf<Int, Float>()
    val myId: Int get() = prefs.getInt("id", 0)

    private fun request(method: String, path: String, body: JSONObject? = null, auth: String? = null): JSONObject {
        val builder = Request.Builder().url(base + path)
        if (auth != null) builder.header("Authorization", "Bearer $auth")
        when (method.uppercase()) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(
                method.uppercase(),
                (body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType())
            )
        }
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", text.ifBlank { "Unexpected server response." }) }
            if (!response.isSuccessful) throw IllegalStateException(json.optString("error").ifBlank { "Server request failed (${response.code})." })
            return json
        }
    }

    private fun resolveMediaUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val uri = URI.create(raw)
            if (uri.isAbsolute) uri.toString() else URI.create("$base/").resolve(uri).toString()
        }.getOrNull()
    }

    fun login(name: String, password: String, dp: String?) {
        if (busy) return
        if (!serverConfigured) {
            error = configurationError
            return
        }
        busy = true
        error = null
        thread(name = "cenima-login") {
            try {
                val json = request("POST", "/api/login", JSONObject().put("name", name).put("password", password))
                val newToken = json.getString("token")
                val me = json.getJSONObject("me")
                if (dp != null) runCatching {
                    request("PUT", "/api/me/dp", JSONObject().put("dp", dp), newToken)
                }
                main.post {
                    prefs.edit().putString("token", newToken).putInt("id", me.getInt("id")).apply()
                    token = newToken
                    toast = "Welcome to Cenima, ${me.getString("name")}."
                    busy = false
                    connect()
                }
            } catch (e: Exception) {
                main.post {
                    error = e.message ?: "Sign-in failed. Check your connection and try again."
                    busy = false
                }
            }
        }
    }

    fun connect() {
        val current = token ?: return
        if (!serverConfigured) {
            error = configurationError
            return
        }
        if (socket != null) return
        val options = IO.Options().apply {
            auth = mapOf("token" to current)
            reconnection = true
            reconnectionAttempts = Int.MAX_VALUE
            reconnectionDelay = 1000
            reconnectionDelayMax = 10000
            timeout = 20000
        }
        val s = IO.socket(URI.create(base), options)
        s.on(Socket.EVENT_CONNECT) {
            main.post {
                connected = true
                error = null
            }
        }
        s.on(Socket.EVENT_DISCONNECT) { args ->
            main.post {
                connected = false
                if (args.firstOrNull() == "io server disconnect") logout()
            }
        }
        s.on(Socket.EVENT_CONNECT_ERROR) { args ->
            val reason = args.firstOrNull()?.toString().orEmpty()
            if (reason.contains("unauthorized", true) || reason.contains("removed", true)) {
                main.post { logout(); toast = "Your session is no longer valid. Please sign in again." }
            } else {
                main.post { connected = false }
            }
        }
        s.on("removed") {
            main.post {
                logout()
                toast = "This member account has been removed."
            }
        }
        s.on("state") { args ->
            runCatching {
                val array = (args[0] as JSONObject).getJSONArray("members")
                val list = (0 until array.length()).map { i ->
                    val m = array.getJSONObject(i)
                    Member(
                        m.getInt("id"), m.getString("name"),
                        if (m.isNull("dp")) null else m.getString("dp"),
                        if (m.isNull("seat")) 0 else m.getInt("seat"),
                        m.optBoolean("micOn", false), m.optBoolean("online", false)
                    )
                }
                main.post { members = list }
            }
        }
        s.on("movie") { args ->
            runCatching {
                val m = args[0] as JSONObject
                val rawUrl = m.optString("url").takeIf { it.isNotBlank() && it != "null" }
                val next = Playback(
                    resolveMediaUrl(rawUrl),
                    m.optString("type").takeIf { it.isNotBlank() && it != "null" },
                    m.optDouble("position", 0.0),
                    m.optDouble("rate", 1.0).toFloat(),
                    m.optBoolean("playing", false),
                    SystemClock.elapsedRealtime(),
                    m.optLong("countdown", 0L).coerceAtLeast(0L),
                    if (m.isNull("subId")) null else m.optLong("subId").takeIf { it > 0L },
                    m.optString("videoId").takeIf { it.isNotBlank() && it != "null" },
                    m.optLong("at", System.currentTimeMillis()),
                    m.optLong("serverTime", System.currentTimeMillis()),
                    m.optLong("revision", 0L),
                    m.optBoolean("stopped", false)
                )
                main.post {
                    val oldSubId = playback?.subId
                    playback = next
                    if (oldSubId != next.subId || requestedSubtitleId != next.subId) {
                        requestedSubtitleId = next.subId
                        subtitleVtt = null
                        if (next.subId == null) {
                            subtitleVtt = ""
                            subtitleLoading = false
                        } else fetchSubtitle(next.subId)
                    }
                }
            }
        }
        s.on("chat") { args ->
            runCatching {
                val a = args[0] as org.json.JSONArray
                val list = (0 until a.length()).map { i ->
                    val m = a.getJSONObject(i)
                    Message(m.getInt("id"), m.getString("name"), m.getString("text"), m.getLong("at"))
                }
                main.post { messages = list }
            }
        }
        s.on("reactions") { args ->
            runCatching {
                val a = args[0] as org.json.JSONArray
                val list = (0 until a.length()).map { a.getInt(it) }
                main.post { reactions = list }
            }
        }
        s.on("reaction") { args ->
            val index = (args.firstOrNull() as? Int) ?: -1
            if (index in 0..3) main.post { burst = Pair(index, SystemClock.elapsedRealtime()) }
        }
        s.on("joined") { args ->
            val name = args.firstOrNull() as? String ?: "A member"
            main.post { toast = "$name joined the room." }
        }
        s.on("voice:mute") {
            main.post { micOn = false; toast = "The room owner muted your microphone." }
        }
        socket = s
        s.connect()
    }

    private fun fetchSubtitle(subId: Long) {
        val currentToken = token ?: return
        subtitleLoading = true
        thread(name = "cenima-subtitles") {
            try {
                val result = request("GET", "/api/subtitle", auth = currentToken)
                val vtt = result.optString("vtt", "")
                main.post {
                    if (playback?.subId == subId) {
                        subtitleVtt = vtt
                        subtitleLoading = false
                        if (vtt.isBlank()) toast = "No subtitles are available for this movie."
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (playback?.subId == subId) {
                        subtitleVtt = ""
                        subtitleLoading = false
                        toast = "Subtitles could not be loaded."
                    }
                }
            }
        }
    }

    fun takeSeat(seat: Int) {
        if (!connected) {
            toast = "Connect to Cenima before choosing a seat."
            return
        }
        socket?.emit("seat:take", arrayOf<Any>(seat), Ack { args ->
            val ok = (args.firstOrNull() as? JSONObject)?.optBoolean("ok") == true
            main.post { toast = if (ok) "Seat $seat is yours." else "That seat is no longer available." }
        })
    }

    fun react(index: Int) {
        if (connected) socket?.emit("react", index)
    }

    fun sendChat(text: String, sent: () -> Unit) {
        if (!connected) {
            toast = "Message not sent. Check your connection."
            return
        }
        socket?.emit("chat:send", arrayOf<Any>(text), Ack { args ->
            val ok = (args.firstOrNull() as? JSONObject)?.optBoolean("ok") == true
            main.post { if (ok) sent() else toast = "Message could not be sent." }
        })
    }

    fun leaveSeat() {
        socket?.emit("leave")
    }

    fun logout() {
        socket?.off()
        socket?.disconnect()
        socket = null
        prefs.edit().clear().apply()
        members = emptyList()
        playback = null
        messages = emptyList()
        subtitleVtt = null
        requestedSubtitleId = null
        micOn = false
        speaking = emptySet()
        connected = false
        token = null
    }
}
