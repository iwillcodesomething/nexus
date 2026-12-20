package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.security.Fingerprint
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLSocket

/**
 * Tek bir TLS bağlantısı üzerinde çerçeve gönderme/alma. Okuma tek iş parçacığından,
 * yazma kilitli. [peerId] TLS'te gerçekten görülen sertifikanın parmak izidir.
 */
class Connection(val socket: SSLSocket, private val maxFrame: Int = FrameCodec.MAX_CONTROL) : Closeable {
    private val input = DataInputStream(BufferedInputStream(socket.inputStream, 64 * 1024))
    private val output = DataOutputStream(BufferedOutputStream(socket.outputStream, 64 * 1024))
    private val seq = AtomicLong(0)
    private val writeLock = Any()
    private val closed = AtomicBoolean(false)

    val peerId: ByteArray = Fingerprint.of(socket.session.peerCertificates[0] as java.security.cert.X509Certificate)
    val remoteAddress: String = socket.inetAddress.hostAddress
    val remotePort: Int = socket.port

    @Volatile var lastReceivedAtMs: Long = System.currentTimeMillis(); private set
    @Volatile var lastSentAtMs: Long = System.currentTimeMillis(); private set

    val isClosed: Boolean get() = closed.get()

    /** [build] boş seq/zaman alanlarıyla bir Envelope döndürür; burada doldurulur. */
    fun send(envelope: Envelope): Long = synchronized(writeLock) {
        val s = seq.incrementAndGet()
        FrameCodec.write(output, envelope.copy(seq = s, sent_at_ms = System.currentTimeMillis()), maxFrame)
        lastSentAtMs = System.currentTimeMillis()
        s
    }

    fun receive(): Envelope? {
        val env = FrameCodec.read(input, maxFrame) ?: return null
        lastReceivedAtMs = System.currentTimeMillis()
        return env
    }

    fun setReadTimeout(ms: Int) { socket.soTimeout = ms }

    override fun close() {
        if (closed.compareAndSet(false, true)) runCatching { socket.close() }
    }
}
