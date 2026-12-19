package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.protocol.v1.Goodbye
import io.github.iwillcodesomething.nexus.protocol.v1.GoodbyeReason
import io.github.iwillcodesomething.nexus.protocol.v1.HelloAck
import io.github.iwillcodesomething.nexus.protocol.v1.Ping
import io.github.iwillcodesomething.nexus.protocol.v1.Pong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** Kontrol kanalındaki karşı cihaz. */
data class PeerInfo(val deviceId: ByteArray, val name: String, val kind: Int) {
    override fun equals(other: Any?) = other is PeerInfo && deviceId.contentEquals(other.deviceId)
    override fun hashCode() = deviceId.contentHashCode()
}

enum class CloseReason { PEER_GOODBYE, PEER_SLEEP, PEER_UNPAIRED, REPLACED, HEARTBEAT_TIMEOUT, IO_ERROR, LOCAL }

/**
 * Kalıcı kontrol kanalı: heartbeat (PROTOCOL §5.2), gelen çerçevelerin dağıtımı ve kapanış.
 * Okuma döngüsü IO iş parçacığında bloklayarak çalışır; yazma Connection kilidiyle.
 */
class ControlSession(
    val connection: Connection,
    val peer: PeerInfo,
    val heartbeatIntervalMs: Long,
    private val scope: CoroutineScope,
    private val onEnvelope: suspend (ControlSession, Envelope) -> Unit = { _, _ -> },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val pendingPings = ConcurrentHashMap<Long, Long>()
    private val _rttMs = MutableStateFlow<Long?>(null)
    val rttMs: StateFlow<Long?> = _rttMs
    val closed = CompletableDeferred<CloseReason>()
    private var jobs: List<Job> = emptyList()

    /** Ölü bağlantı eşiği: 2·I + 5 sn. */
    val deadAfterMs: Long get() = 2 * heartbeatIntervalMs + 5_000

    fun start(): ControlSession {
        jobs = listOf(
            scope.launch(Dispatchers.IO) { readLoop() },
            scope.launch(Dispatchers.IO) { heartbeatLoop() },
        )
        return this
    }

    fun send(envelope: Envelope): Long = connection.send(envelope)

    /** Hemen bir Ping gönder (ör. arayüz "yenile"). */
    fun ping(): Long {
        val nonce = Random.nextLong()
        pendingPings[nonce] = clock()
        return send(Envelope(ping = Ping(nonce)))
    }

    private suspend fun readLoop() {
        try {
            while (scope.isActive && !connection.isClosed) {
                val env = connection.receive() ?: return finish(CloseReason.IO_ERROR)
                val ping = env.ping
                val pong = env.pong
                val goodbye = env.goodbye
                when {
                    ping != null -> send(Envelope(reply_to = env.seq, pong = Pong(ping.nonce)))
                    pong != null -> pendingPings.remove(pong.nonce)?.let { _rttMs.value = clock() - it }
                    goodbye != null -> return finish(
                        when (goodbye.reason) {
                            GoodbyeReason.GOODBYE_REASON_SLEEP -> CloseReason.PEER_SLEEP
                            GoodbyeReason.GOODBYE_REASON_UNPAIRED -> CloseReason.PEER_UNPAIRED
                            GoodbyeReason.GOODBYE_REASON_REPLACED -> CloseReason.REPLACED
                            else -> CloseReason.PEER_GOODBYE
                        },
                    )
                    else -> onEnvelope(this, env)
                }
            }
        } catch (_: Exception) {
            finish(CloseReason.IO_ERROR)
        }
    }

    private suspend fun heartbeatLoop() {
        val tick = minOf(1_000L, heartbeatIntervalMs / 4).coerceAtLeast(50)
        while (scope.isActive && !closed.isCompleted) {
            delay(tick)
            val now = clock()
            if (now - connection.lastReceivedAtMs > deadAfterMs) return finish(CloseReason.HEARTBEAT_TIMEOUT)
            if (now - connection.lastSentAtMs >= heartbeatIntervalMs) runCatching { ping() }.onFailure { return finish(CloseReason.IO_ERROR) }
            // Çok eski cevapsız ping'leri unut.
            pendingPings.entries.removeIf { now - it.value > deadAfterMs }
        }
    }

    /** Düzgün kapanış: Goodbye + soket kapatma. */
    fun close(reason: GoodbyeReason = GoodbyeReason.GOODBYE_REASON_SHUTDOWN, local: CloseReason = CloseReason.LOCAL) {
        runCatching { send(Envelope(goodbye = Goodbye(reason))) }
        finish(local)
    }

    private fun finish(reason: CloseReason) {
        closed.complete(reason)
        connection.close()
        jobs.forEach { it.cancel() }
    }

    companion object {
        fun fromAck(connection: Connection, ack: HelloAck, scope: CoroutineScope, onEnvelope: suspend (ControlSession, Envelope) -> Unit = { _, _ -> }) =
            ControlSession(
                connection,
                PeerInfo(ack.device_id.toByteArray(), ack.device_name, ack.device_kind.value),
                ack.heartbeat_interval_ms.toLong(),
                scope,
                onEnvelope,
            )
    }
}
