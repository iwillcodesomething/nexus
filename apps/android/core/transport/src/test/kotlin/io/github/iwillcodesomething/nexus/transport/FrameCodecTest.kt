package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.protocol.v1.Ping
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class FrameCodecTest {
    @Test fun roundTrip() {
        val buf = ByteArrayOutputStream()
        FrameCodec.write(DataOutputStream(buf), Envelope(seq = 1, ping = Ping(42)))
        FrameCodec.write(DataOutputStream(buf), Envelope(seq = 2, ping = Ping(43)))
        val input = DataInputStream(ByteArrayInputStream(buf.toByteArray()))
        assertEquals(42L, FrameCodec.read(input)!!.ping!!.nonce)
        assertEquals(43L, FrameCodec.read(input)!!.ping!!.nonce)
        assertNull(FrameCodec.read(input))
    }

    @Test fun rejectsOversizedLengthWithoutAllocating() {
        val bytes = byteArrayOf(0x7f, 0, 0, 0)
        assertFailsWith<FrameCodec.FrameTooLarge> { FrameCodec.read(DataInputStream(ByteArrayInputStream(bytes))) }
    }

    @Test fun rejectsZeroLength() {
        assertFailsWith<FrameCodec.EmptyFrame> { FrameCodec.read(DataInputStream(ByteArrayInputStream(ByteArray(4)))) }
    }

    @Test fun backoffSchedule() {
        assertEquals(listOf(1_000L, 2_000, 4_000, 8_000, 16_000, 32_000, 60_000, 60_000), (0..7).map { Backoff.baseDelayMs(it) })
        repeat(100) { val d = Backoff.delayMs(6); assert(d in 48_000..72_000) }
    }
}
