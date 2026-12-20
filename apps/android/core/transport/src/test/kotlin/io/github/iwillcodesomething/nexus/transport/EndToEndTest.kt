package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.DeviceKind
import io.github.iwillcodesomething.nexus.security.InMemoryPeerStore
import io.github.iwillcodesomething.nexus.security.NexusTls
import io.github.iwillcodesomething.nexus.security.PeerRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Bir JVM içinde gerçek TLS 1.3 soketleriyle sunucu ↔ istemci. */
class EndToEndTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val macId = TestIdentities.create("mac")
    private val phoneId = TestIdentities.create("phone")
    private val mac = LocalDevice("Test Mac", DeviceKind.DEVICE_KIND_MAC, "test", heartbeatIntervalMs = 10_000)
    private val phone = LocalDevice("Test S25+", DeviceKind.DEVICE_KIND_PHONE, "test", heartbeatIntervalMs = 10_000)
    private val macPeers = InMemoryPeerStore()

    @AfterTest fun tearDown() { scope.cancel() }

    private fun server(confirm: suspend (String, String) -> Boolean = { _, _ -> true }, port: Int = 0) =
        NexusServer(macId, mac, macPeers, scope, confirmSas = confirm).start(port)

    private fun addr(s: NexusServer) = InetSocketAddress("127.0.0.1", s.port)

    @Test fun qrPairingThenPingPong() = runBlocking {
        val s = server()
        val qr = s.openPairing(listOf("127.0.0.1"))
        val record = PairingClient(phoneId, phone).pairWithQr(qr, addr(s))
        assertContentEquals(macId.deviceId, record.deviceId)
        assertEquals("Test Mac", record.name)
        withTimeout(2_000) { while (!macPeers.isTrusted(phoneId.deviceId)) delay(10) }

        val client = NexusClient(phoneId, phone, record, scope, { listOf(addr(s)) })
        client.start()
        val connected = withTimeout(5_000) { client.state.filterIsInstance<LinkState.Connected>().first() }
        repeat(100) { connected.session.ping() }
        val rtt = withTimeout(5_000) { connected.session.rttMs.filterNotNull().first() }
        assertTrue(rtt >= 0)
        assertEquals(1, s.sessions().size)
        client.stop(); s.close()
    }

    @Test fun qrWithWrongSecretIsRejectedAndNotTrusted() = runBlocking {
        val s = server()
        val qr = s.openPairing(listOf("127.0.0.1"))
        val bad = qr.copy(secret = ByteArray(16))
        assertFailsWith<PairingFailed> { PairingClient(phoneId, phone).pairWithQr(bad, addr(s)) }
        assertTrue(!macPeers.isTrusted(phoneId.deviceId))
        s.close()
    }

    @Test fun qrPinsServerFingerprint() = runBlocking {
        val s = server()
        val qr = s.openPairing(listOf("127.0.0.1")).copy(serverFingerprint = ByteArray(32))
        assertFailsWith<Exception> { PairingClient(phoneId, phone).pairWithQr(qr, addr(s)) }
        s.close()
    }

    @Test fun sasPairingShowsSameCodeOnBothSides() = runBlocking {
        var macCode = ""
        val s = server(confirm = { code, _ -> macCode = code; true })
        s.openPairing(listOf("127.0.0.1"))
        var phoneCode = ""
        val record = PairingClient(phoneId, phone).pairWithSas(addr(s)) { code, _ -> phoneCode = code; true }
        assertEquals(6, phoneCode.length)
        assertEquals(macCode, phoneCode)
        assertContentEquals(macId.deviceId, record.deviceId)
        assertTrue(macPeers.isTrusted(phoneId.deviceId))
        s.close()
    }

    @Test fun sasRejectedOnMacIsNotTrusted() = runBlocking {
        val s = server(confirm = { _, _ -> false })
        s.openPairing(listOf("127.0.0.1"))
        assertFailsWith<PairingFailed> { PairingClient(phoneId, phone).pairWithSas(addr(s)) { _, _ -> true } }
        assertTrue(!macPeers.isTrusted(phoneId.deviceId))
        s.close()
    }

    @Test fun untrustedDeviceCannotOpenControlChannel() = runBlocking {
        val s = server()
        val stranger = TestIdentities.create("stranger")
        val ctx = NexusTls.context(stranger) { true }
        assertFailsWith<Exception> {
            val conn = Connection(Tls.connect(ctx, addr(s)))
            Handshake.clientOpen(conn, Handshake.hello(phone, stranger.deviceId, ChannelKind.CHANNEL_KIND_CONTROL))
        }
        s.close()
    }

    @Test fun pairingClosedWithoutWindow() = runBlocking {
        val s = server()
        assertFailsWith<Exception> { PairingClient(phoneId, phone).pairWithSas(addr(s)) { _, _ -> true } }
        s.close()
    }

    @Test fun reconnectsAfterServerRestart() = runBlocking {
        val s1 = server()
        val record = PairingClient(phoneId, phone).pairWithQr(s1.openPairing(listOf("127.0.0.1")), addr(s1))
        val port = s1.port
        val target = InetSocketAddress("127.0.0.1", port)
        val client = NexusClient(phoneId, phone, record, scope, { listOf(target) })
        client.start()
        val first = withTimeout(5_000) { client.state.filterIsInstance<LinkState.Connected>().first() }
        s1.close()
        withTimeout(5_000) { first.session.closed.await() }
        // Eski dinleyici soketin çekirdekte tamamen kapanması birkaç yüz ms sürebilir.
        var s2: NexusServer? = null
        val deadline = System.currentTimeMillis() + 10_000
        while (s2 == null) {
            s2 = runCatching { server(port = port) }.getOrElse { if (System.currentTimeMillis() > deadline) throw it; delay(200); null }
        }
        client.nudge()
        val second = withTimeout(10_000) {
            client.state.filterIsInstance<LinkState.Connected>().first { it.session !== first.session }
        }
        assertContentEquals(macId.deviceId, second.session.peer.deviceId)
        client.stop(); s2.close()
    }

    @Test fun peerRecordForPhoneHasKind() = runBlocking {
        val s = server()
        PairingClient(phoneId, phone).pairWithQr(s.openPairing(listOf("127.0.0.1")), addr(s))
        withTimeout(2_000) { while (!macPeers.isTrusted(phoneId.deviceId)) delay(10) }
        val rec: PeerRecord = macPeers.find(phoneId.deviceId)!!
        assertEquals(DeviceKind.DEVICE_KIND_PHONE.value, rec.kind)
        s.close()
    }
}
