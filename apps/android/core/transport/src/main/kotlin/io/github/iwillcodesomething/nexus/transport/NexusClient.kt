package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.security.DeviceIdentity
import io.github.iwillcodesomething.nexus.security.NexusTls
import io.github.iwillcodesomething.nexus.security.PeerRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress

sealed interface LinkState {
    data object Idle : LinkState
    data class Connecting(val attempt: Int) : LinkState
    data class Connected(val session: ControlSession) : LinkState
    data class Waiting(val attempt: Int, val delayMs: Long, val lastError: String?) : LinkState
    data object PeerAsleep : LinkState
    data object Unpaired : LinkState
}

/**
 * Eşleşmiş bir cihaza kalıcı kontrol bağlantısını açık tutar (PROTOCOL §5.3).
 * [resolve] adres listesi döndürür: önce son bilinen IP, sonra mDNS sonuçları.
 */
class NexusClient(
    private val identity: DeviceIdentity,
    private val local: LocalDevice,
    private val peer: PeerRecord,
    private val scope: CoroutineScope,
    private val resolve: suspend () -> List<InetSocketAddress>,
    private val onEnvelope: suspend (ControlSession, Envelope) -> Unit = { _, _ -> },
) {
    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = _state
    private val nudges = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    /** Ağ değişti, mDNS'te göründü, Mac uyandı: beklemeyi kısa kes. */
    fun nudge() { nudges.trySend(Unit) }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var attempt = 0
            while (isActive) {
                _state.value = LinkState.Connecting(attempt)
                val session = runCatching { connectOnce() }
                val s = session.getOrNull()
                if (s != null) {
                    attempt = 0
                    _state.value = LinkState.Connected(s)
                    val reason = s.closed.await()
                    if (reason == CloseReason.PEER_UNPAIRED) { _state.value = LinkState.Unpaired; return@launch }
                    if (reason == CloseReason.PEER_SLEEP) {
                        // Uyuyan Mac'i boşa denemek yerine mDNS'te görünmesini (nudge) bekle; yine de 60 sn'de bir dene.
                        _state.value = LinkState.PeerAsleep
                        waitOrNudge(60_000)
                        continue
                    }
                    continue
                }
                val delayMs = Backoff.delayMs(attempt)
                _state.value = LinkState.Waiting(attempt, delayMs, session.exceptionOrNull()?.message)
                waitOrNudge(delayMs)
                attempt++
            }
        }
    }

    private suspend fun waitOrNudge(ms: Long) {
        select<Unit> {
            nudges.onReceive { }
            onTimeout(ms) { }
        }
    }

    private suspend fun connectOnce(): ControlSession = withContext(Dispatchers.IO) {
        val ctx = NexusTls.context(identity) { it.contentEquals(peer.deviceId) }
        var last: Exception? = null
        for (address in resolve()) {
            try {
                val conn = Connection(Tls.connect(ctx, address))
                val ack = Handshake.clientOpen(conn, Handshake.hello(local, identity.deviceId, ChannelKind.CHANNEL_KIND_CONTROL))
                return@withContext ControlSession.fromAck(conn, ack, scope, onEnvelope).start()
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("adres bulunamadı")
    }

    fun stop() {
        job?.cancel()
        (state.value as? LinkState.Connected)?.session?.close()
        _state.value = LinkState.Idle
    }
}
