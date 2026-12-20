package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.DeviceKind
import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.protocol.v1.Error
import io.github.iwillcodesomething.nexus.protocol.v1.ErrorCode
import io.github.iwillcodesomething.nexus.protocol.v1.Hello
import io.github.iwillcodesomething.nexus.protocol.v1.HelloAck
import io.github.iwillcodesomething.nexus.protocol.v1.Module
import io.github.iwillcodesomething.nexus.protocol.v1.ModuleCapability
import io.github.iwillcodesomething.nexus.protocol.v1.ProtocolVersion
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/** Bu cihazı Hello'da tanıtan bilgiler. */
data class LocalDevice(
    val name: String,
    val kind: DeviceKind,
    val appVersion: String,
    val modules: List<ModuleCapability> = listOf(ModuleCapability(Module.MODULE_CORE, 1)),
    val heartbeatIntervalMs: Int = Protocol.DEFAULT_HEARTBEAT_MS,
)

object Protocol {
    const val MAJOR = 1
    const val MINOR = 0
    const val DEFAULT_HEARTBEAT_MS = 30_000
    const val MIN_HEARTBEAT_MS = 10_000
    const val MAX_HEARTBEAT_MS = 120_000
    const val HELLO_TIMEOUT_MS = 5_000
    const val PAIRING_TIMEOUT_MS = 120_000
}

class ProtocolException(val code: ErrorCode, message: String) : IOException(message)

object Tls {
    fun connect(context: SSLContext, address: InetSocketAddress, timeoutMs: Int = 5_000): SSLSocket {
        val raw = java.net.Socket()
        raw.connect(address, timeoutMs)
        raw.tcpNoDelay = true
        raw.keepAlive = true
        val socket = context.socketFactory.createSocket(raw, address.hostString, address.port, true) as SSLSocket
        socket.enabledProtocols = arrayOf("TLSv1.3")
        socket.sslParameters = socket.sslParameters.apply { applicationProtocols = arrayOf(io.github.iwillcodesomething.nexus.security.NexusTls.ALPN) }
        socket.soTimeout = timeoutMs
        socket.startHandshake()
        return socket
    }

    fun listen(context: SSLContext, port: Int = 0): SSLServerSocket {
        val server = context.serverSocketFactory.createServerSocket() as SSLServerSocket
        server.reuseAddress = true // yeniden başlatmada aynı porta hemen bağlanabilmek için
        server.bind(java.net.InetSocketAddress(port))
        server.enabledProtocols = arrayOf("TLSv1.3")
        server.needClientAuth = true
        server.sslParameters = server.sslParameters.apply {
            needClientAuth = true
            applicationProtocols = arrayOf(io.github.iwillcodesomething.nexus.security.NexusTls.ALPN)
        }
        return server
    }
}

object Handshake {
    fun hello(local: LocalDevice, deviceId: ByteArray, channel: ChannelKind, transferId: ByteArray? = null, bulkToken: ByteArray? = null) = Hello(
        version = ProtocolVersion(Protocol.MAJOR, Protocol.MINOR),
        device_id = deviceId.toByteString(),
        device_name = local.name,
        device_kind = local.kind,
        app_version = local.appVersion,
        capabilities = local.modules,
        heartbeat_interval_ms = local.heartbeatIntervalMs,
        channel = channel,
        transfer_id = (transferId ?: ByteArray(0)).toByteString(),
        bulk_token = (bulkToken ?: ByteArray(0)).toByteString(),
    )

    /** İstemci: Hello gönder, HelloAck bekle. */
    fun clientOpen(conn: Connection, hello: Hello): HelloAck {
        conn.setReadTimeout(Protocol.HELLO_TIMEOUT_MS)
        conn.send(Envelope(hello = hello))
        val reply = try { conn.receive() } catch (e: SocketTimeoutException) { throw IOException("HelloAck gelmedi", e) }
            ?: throw IOException("bağlantı HelloAck'ten önce kapandı")
        val ack = reply.hello_ack ?: throw ProtocolException(ErrorCode.ERROR_CODE_MALFORMED, "beklenen HelloAck")
        if (!ack.accepted) throw ProtocolException(ack.error?.code ?: ErrorCode.ERROR_CODE_INTERNAL, "reddedildi: ${ack.error?.detail}")
        if (!ack.device_id.toByteArray().contentEquals(conn.peerId)) throw ProtocolException(ErrorCode.ERROR_CODE_MALFORMED, "HelloAck kimliği sertifikayla uyuşmuyor")
        conn.setReadTimeout(0)
        return ack
    }

    /** Sunucu: ilk çerçevenin Hello olduğunu ve kimliğin sertifikayla uyuştuğunu doğrula. */
    fun serverReadHello(conn: Connection): Hello {
        conn.setReadTimeout(Protocol.HELLO_TIMEOUT_MS)
        val env = conn.receive() ?: throw IOException("Hello'dan önce kapandı")
        val hello = env.hello ?: throw ProtocolException(ErrorCode.ERROR_CODE_MALFORMED, "ilk çerçeve Hello değil")
        if (!hello.device_id.toByteArray().contentEquals(conn.peerId)) throw ProtocolException(ErrorCode.ERROR_CODE_MALFORMED, "Hello kimliği sertifikayla uyuşmuyor")
        conn.setReadTimeout(0)
        return hello
    }

    fun negotiate(local: LocalDevice, deviceId: ByteArray, hello: Hello): HelloAck {
        val v = hello.version
        if (v == null || v.major != Protocol.MAJOR) {
            return reject(local, deviceId, ErrorCode.ERROR_CODE_UNSUPPORTED_VERSION, "major ${v?.major}")
        }
        val theirs = hello.capabilities.associate { it.module to it.version }
        val common = local.modules.mapNotNull { m -> theirs[m.module]?.let { ModuleCapability(m.module, minOf(it, m.version)) } }
        val interval = maxOf(hello.heartbeat_interval_ms, local.heartbeatIntervalMs)
            .coerceIn(Protocol.MIN_HEARTBEAT_MS, Protocol.MAX_HEARTBEAT_MS)
        return HelloAck(
            accepted = true,
            version = ProtocolVersion(Protocol.MAJOR, minOf(v.minor, Protocol.MINOR)),
            device_id = deviceId.toByteString(),
            device_name = local.name,
            device_kind = local.kind,
            app_version = local.appVersion,
            capabilities = common,
            heartbeat_interval_ms = interval,
            session_id = io.github.iwillcodesomething.nexus.security.PairingCrypto.randomBytes(16).toByteString(),
        )
    }

    fun reject(local: LocalDevice, deviceId: ByteArray, code: ErrorCode, detail: String) = HelloAck(
        accepted = false,
        version = ProtocolVersion(Protocol.MAJOR, Protocol.MINOR),
        device_id = deviceId.toByteString(),
        device_name = local.name,
        device_kind = local.kind,
        error = Error(code, detail),
    )
}
