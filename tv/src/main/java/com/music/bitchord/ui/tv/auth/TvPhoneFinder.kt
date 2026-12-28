package com.music.bitchord.ui.tv.auth

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.music.bitchord.connect.ConnectError
import com.music.bitchord.connect.ConnectMessage
import com.music.bitchord.connect.ConnectProtocol
import com.music.bitchord.connect.LanConnect
import com.music.bitchord.connect.SignInHandoff
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.engine.cio.endpoint
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.pingInterval
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.close
import java.net.Inet4Address
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A phone on this network with BitChord open. */
data class TvPhone(val id: String, val name: String, val host: String, val port: Int)

/** The phones around this TV: who is here, pairing with one, and a standing connection to those paired. */
object TvPhones {
    private const val RETRY_MS = 5_000L
    private val scope = MainScope()

    /** One search for everybody who asks: Android refuses a lookup while another is running. */
    lateinit var nearby: StateFlow<List<TvPhone>>
        private set

    fun start(context: Context) {
        nearby = findPhones(context)
            .retry { delay(RETRY_MS); true }
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
        scope.launch { LanConnect.enabled.collectLatest { if (it) keepLinked() } }
    }

    /** Stays connected to every paired phone that is around, so each can control this TV and be played on. */
    private suspend fun keepLinked() = coroutineScope {
        val links = HashMap<String, Job>()
        combine(nearby, LanConnect.paired) { phones, paired -> phones.filter { phone -> paired.any { it.id == phone.id } } }
            .collect { known ->
                known.forEach { phone ->
                    if (links[phone.id]?.isActive == true) return@forEach
                    links[phone.id] = launch {
                        // Looked up again each time: a phone's app restarts on another port, or is forgotten.
                        while (LanConnect.paired.value.any { it.id == phone.id }) {
                            val here = nearby.value.firstOrNull { it.id == phone.id } ?: break
                            call(here) { LanConnect.linkPhone(it) }
                            delay(RETRY_MS)
                        }
                    }
                }
            }
    }

    /** True once [phone]'s owner accepted the code; the connection itself follows from [keepLinked]. */
    suspend fun pair(phone: TvPhone, onCode: (String) -> Unit): Boolean =
        call(phone) { LanConnect.pairWithPhone(it, onCode) } == true

    /** Asks [phone] for its account: a SignInAccount once its owner approves, or the [ConnectError] that ended it. */
    internal suspend fun signIn(phone: TvPhone, onCode: (String) -> Unit): ConnectMessage =
        call(phone) { SignInHandoff.ask(it, LanConnect.name.value.ifBlank { "BitChord TV" }, onCode) } ?: ConnectError("failed")

    /** [talk] over a connection to [phone], closed after; null when that failed. */
    private suspend fun <T> call(phone: TvPhone, talk: suspend (DefaultWebSocketSession) -> T): T? {
        val client = phoneClient()
        var ws: DefaultWebSocketSession? = null
        return try {
            ws = client.webSocketSession(host = phone.host, port = phone.port, path = ConnectProtocol.PATH)
            talk(ws)
        } catch (cancelled: CancellationException) {
            // A socket that closes under a read is cancelled too; only this call's own end is passed on.
            currentCoroutineContext().ensureActive()
            null
        } catch (_: Exception) {
            null
        } finally {
            // Said out loud, so a request given up on here leaves the phone's screen too.
            withContext(NonCancellable) { withTimeoutOrNull(1_000) { runCatching { ws?.close() } } }
            ws?.cancel()
            client.close()
        }
    }
}

/**
 * Gives up on a phone that has said nothing for [silenceMs], pings included: one that is
 * asleep takes the call and never answers. A coroutine timeout ends that wait too, but
 * leaves the socket open.
 */
internal fun phoneClient(silenceMs: Long = 20_000) = HttpClient(CIO) {
    engine { endpoint { socketTimeout = silenceMs } }
    install(WebSockets) {
        pingInterval = 10.seconds
        maxFrameSize = 2L * 1024 * 1024
    }
}

/** Looks phones up; null while a lookup is unanswered, since older Android refuses that manager any other. */
private var lookups: NsdManager? = null

/** The phones here now, by the "signin" mark they advertise; computers never do, and nor do other TVs. */
private fun findPhones(context: Context): Flow<List<TvPhone>> = callbackFlow {
    val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    if (nsd == null) {
        send(emptyList())
        awaitClose()
        return@callbackFlow
    }
    val phones = LinkedHashMap<String, TvPhone>()
    val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
    val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) {
            found.trySend(info)
        }
        override fun onServiceLost(info: NsdServiceInfo) {
            launch { if (phones.remove(info.serviceName) != null) send(phones.values.toList()) }
        }
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, error: Int) {
            close(IllegalStateException("discovery failed: $error"))
        }
        override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
    }
    // One at a time: Android refuses a second lookup while one is running.
    launch {
        for (info in found) {
            // A context of its own, because each keeps one manager.
            val manager = lookups ?: context.createConfigurationContext(context.resources.configuration)
                .getSystemService(NsdManager::class.java)
            lookups = null
            val answered = CompletableDeferred<Unit>()
            manager.resolve(info) { phone ->
                launch {
                    if (phone != null) phones[info.serviceName] = phone
                    send(phones.values.toList())
                }
                answered.complete(Unit)
            }
            // A phone that has just left never answers. The next one gets its turn; a late answer still counts.
            if (withTimeoutOrNull(5_000) { answered.await() } != null) lookups = manager
        }
    }
    runCatching { nsd.discoverServices(ConnectProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure(::close)
    awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
}

@Suppress("DEPRECATION") // Its replacement needs Android 14, and TVs older than that are the common case.
private fun NsdManager.resolve(info: NsdServiceInfo, onAnswer: (TvPhone?) -> Unit) = resolveService(
    info,
    object : NsdManager.ResolveListener {
        override fun onResolveFailed(info: NsdServiceInfo, error: Int) = onAnswer(null)
        override fun onServiceResolved(info: NsdServiceInfo) {
            val addresses = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
            // shortcut: IPv4 only, until a home network without it turns up.
            val host = addresses.firstOrNull { it is Inet4Address }?.hostAddress
            val id = info.attributes["id"]?.decodeToString()
            onAnswer(if (host != null && id != null && "signin" in info.attributes) TvPhone(id, info.serviceName, host, info.port) else null)
        }
    },
)
