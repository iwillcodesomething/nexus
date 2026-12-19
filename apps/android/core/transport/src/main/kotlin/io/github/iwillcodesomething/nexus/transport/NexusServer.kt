package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.protocol.v1.ErrorCode
import io.github.iwillcodesomething.nexus.protocol.v1.GoodbyeReason
import io.github.iwillcodesomething.nexus.security.DeviceIdentity
import io.github.iwillcodesomething.nexus.security.Fingerprint
import io.github.iwillcodesomething.nexus.security.NexusTls
import io.github.iwillcodesomething.nexus.security.PeerRecord
import io.github.iwillcodesomething.nexus.security.PeerStore
import io.github.iwillcodesomething.nexus.security.QrPairingInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Dinleyen taraf (Faz 1'de Mac'in görevi; JVM'de testler ve Faz 2'de Android için).
 * Mac uygulaması aynı kuralları Swift ile uygular.
 */
class NexusServer(
    private val identity: DeviceIdentity,
    private val local: LocalDevice,
    private val peers: PeerStore,
    private val scope: CoroutineScope,
    private val confirmSas: suspend (code: String, peerName: String) -> Boolean = { _, _ -> false },
    private val onPaired: (PeerRecord) -> Unit = {},
    private val onSession: (ControlSession) -> Unit = {},
    private val onEnvelope: suspend (ControlSession, Envelope) -> Unit = { _, _ -> },
) : Closeable {
    @Volatile private var window: PairingWindow? = null
    private var failures = 0
    private var lockedUntilMs = 0L
    private val sessions = ConcurrentHashMap<String, ControlSession>()
    private lateinit var server: SSLServerSocket

    val port: Int get() = server.localPort
    fun sessions(): List<ControlSession> = sessions.values.toList()

    private val pairingOpen: Boolean get() = window?.isOpen == true && System.currentTimeMillis() >= lockedUntilMs

    fun start(port: Int = 0): NexusServer {
        // TLS düzeyi: eşleşme penceresi açıksa herkes, değilse yalnız güvenilir cihazlar.
        val ctx = NexusTls.context(identity) { fp -> pairingOpen || peers.isTrusted(fp) }
        server = Tls.listen(ctx, port)
        scope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val socket = runCatching { server.accept() as SSLSocket }.getOrNull() ?: break
                scope.launch(Dispatchers.IO) { handle(socket) }
            }
        }
        return this
    }

    /** "Yeni cihaz eşle": QR bilgisini döndürür. */
    fun openPairing(hosts: List<String>): QrPairingInfo {
        val w = PairingWindow()
        window = w
        return QrPairingInfo(hosts, port, identity.deviceId, w.secret)
    }

    fun closePairing() { window = null }

    private suspend fun handle(socket: SSLSocket) {
        val conn = try {
            socket.soTimeout = Protocol.HELLO_TIMEOUT_MS
            socket.startHandshake()
            Connection(socket)
        } catch (_: Exception) { runCatching { socket.close() }; return }
        try {
            val hello = Handshake.serverReadHello(conn)
            when (hello.channel) {
                ChannelKind.CHANNEL_KIND_PAIRING -> handlePairing(conn, hello.device_name, hello.device_kind.value, hello)
                ChannelKind.CHANNEL_KIND_CONTROL -> handleControl(conn, hello)
                else -> { conn.send(Envelope(hello_ack = Handshake.reject(local, identity.deviceId, ErrorCode.ERROR_CODE_UNSUPPORTED_MODULE, "kanal desteklenmiyor"))); conn.close() }
            }
        } catch (_: Exception) {
            conn.close()
        }
    }

    private suspend fun handlePairing(conn: Connection, name: String, kind: Int, hello: io.github.iwillcodesomething.nexus.protocol.v1.Hello) {
        val w = window
        if (w == null || !pairingOpen) {
            val code = if (System.currentTimeMillis() < lockedUntilMs) ErrorCode.ERROR_CODE_RATE_LIMITED else ErrorCode.ERROR_CODE_NOT_PAIRED
            conn.send(Envelope(hello_ack = Handshake.reject(local, identity.deviceId, code, "eşleşme modu kapalı")))
            conn.close(); return
        }
        conn.send(Envelope(hello_ack = Handshake.negotiate(local, identity.deviceId, hello)))
        try {
            val record = PairingServer(identity).handle(conn, name, kind, w, confirmSas)
            peers.put(record)
            failures = 0
            window = null
            onPaired(record)
        } catch (e: PairingFailed) {
            if (e.code != ErrorCode.ERROR_CODE_CANCELLED) {
                failures++
                if (failures >= 3) { lockedUntilMs = System.currentTimeMillis() + 60_000; failures = 0 }
            }
        } finally {
            conn.close()
        }
    }

    private fun handleControl(conn: Connection, hello: io.github.iwillcodesomething.nexus.protocol.v1.Hello) {
        if (!peers.isTrusted(conn.peerId)) {
            conn.send(Envelope(hello_ack = Handshake.reject(local, identity.deviceId, ErrorCode.ERROR_CODE_NOT_PAIRED, "eşleşmemiş")))
            conn.close(); return
        }
        val ack = Handshake.negotiate(local, identity.deviceId, hello)
        conn.send(Envelope(hello_ack = ack))
        if (!ack.accepted) { conn.close(); return }
        val key = Fingerprint.toBase64Url(conn.peerId)
        // Çift bağlantı (PROTOCOL §5.4): Faz 1'de bağlanan hep istemci olduğu için yeni bağlantı kazanır.
        sessions.remove(key)?.close(GoodbyeReason.GOODBYE_REASON_REPLACED, CloseReason.REPLACED)
        val session = ControlSession(conn, PeerInfo(conn.peerId, hello.device_name, hello.device_kind.value),
            ack.heartbeat_interval_ms.toLong(), scope, onEnvelope).start()
        sessions[key] = session
        scope.launch { session.closed.await(); sessions.remove(key, session) }
        onSession(session)
    }

    fun unpair(deviceId: ByteArray) {
        peers.remove(deviceId)
        sessions.remove(Fingerprint.toBase64Url(deviceId))?.let {
            runCatching { it.send(Envelope(unpair = io.github.iwillcodesomething.nexus.protocol.v1.Unpair())) }
            it.close(GoodbyeReason.GOODBYE_REASON_UNPAIRED)
        }
    }

    override fun close() {
        sessions.values.forEach { it.close(GoodbyeReason.GOODBYE_REASON_SHUTDOWN) }
        runCatching { server.close() }
    }
}
