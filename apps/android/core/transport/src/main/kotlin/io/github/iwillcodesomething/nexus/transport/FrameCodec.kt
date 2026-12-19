package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException

/** 4 bayt büyük-endian uzunluk + Envelope (PROTOCOL §2). */
object FrameCodec {
    const val MAX_CONTROL = 1_048_576
    const val MAX_BULK = 1_048_576 + 65_536

    class FrameTooLarge(val length: Int) : IOException("çerçeve çok büyük: $length")
    class EmptyFrame : IOException("boş çerçeve")

    fun encode(envelope: Envelope): ByteArray {
        val body = Envelope.ADAPTER.encode(envelope)
        val out = ByteArray(4 + body.size)
        val n = body.size
        out[0] = (n ushr 24).toByte(); out[1] = (n ushr 16).toByte(); out[2] = (n ushr 8).toByte(); out[3] = n.toByte()
        System.arraycopy(body, 0, out, 4, n)
        return out
    }

    fun write(out: DataOutputStream, envelope: Envelope, max: Int = MAX_CONTROL) {
        val body = Envelope.ADAPTER.encode(envelope)
        if (body.isEmpty()) throw EmptyFrame()
        if (body.size > max) throw FrameTooLarge(body.size)
        out.writeInt(body.size)
        out.write(body)
        out.flush()
    }

    /** Akış temiz kapandıysa null döner. */
    fun read(input: DataInputStream, max: Int = MAX_CONTROL): Envelope? {
        val length = try { input.readInt() } catch (_: EOFException) { return null }
        if (length == 0) throw EmptyFrame()
        if (length < 0 || length > max) throw FrameTooLarge(length)
        val body = ByteArray(length)
        input.readFully(body)
        return Envelope.ADAPTER.decode(body)
    }
}
