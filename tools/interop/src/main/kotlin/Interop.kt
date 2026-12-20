package io.github.iwillcodesomething.nexus.tools

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.DeviceKind
import io.github.iwillcodesomething.nexus.security.DeviceIdentity
import io.github.iwillcodesomething.nexus.security.Fingerprint
import io.github.iwillcodesomething.nexus.security.NexusTls
import io.github.iwillcodesomething.nexus.security.QrPairingInfo
import io.github.iwillcodesomething.nexus.security.StaticIdentity
import io.github.iwillcodesomething.nexus.transport.Connection
import io.github.iwillcodesomething.nexus.transport.Handshake
import io.github.iwillcodesomething.nexus.transport.LinkState
import io.github.iwillcodesomething.nexus.transport.LocalDevice
import io.github.iwillcodesomething.nexus.transport.NexusClient
import io.github.iwillcodesomething.nexus.transport.PairingClient
import io.github.iwillcodesomething.nexus.transport.Tls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.util.Date
import kotlin.system.exitProcess

/**
 * Kullanım: interop <sunucu-çıktı-dosyası>
 * Dosyada nexus-testserver'ın yazdığı "QR=" satırları bulunur; her eşleşmeden sonra yeni QR yazılır.
 */
fun main(args: Array<String>): Unit = runBlocking<Unit> {
    val log = File(args[0])
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val phone = LocalDevice("CI Android", DeviceKind.DEVICE_KIND_PHONE, "interop", heartbeatIntervalMs = 10_000)
    var failed = false
    fun check(name: String, block: suspend () -> Unit) = runBlocking {
        try { withTimeout(30_000) { block() }; println("GEÇTİ  $name") } catch (e: Throwable) { failed = true; println("KALDI  $name: $e") }
    }

    suspend fun latestQr(after: Int): Pair<QrPairingInfo, Int> {
        while (true) {
            val lines = log.readLines().filter { it.startsWith("QR=") }
            if (lines.size > after) return QrPairingInfo.parse(lines.last().removePrefix("QR=")) to lines.size
            delay(100)
        }
    }

    val a = softwareIdentity("a")
    var (qr, seen) = latestQr(0)
    val address = InetSocketAddress("127.0.0.1", qr.port)
    lateinit var macRecord: io.github.iwillcodesomething.nexus.security.PeerRecord

    check("QR ile eşleşme (Kotlin istemci ↔ Swift sunucu)") {
        macRecord = PairingClient(a, phone).pairWithQr(qr, address)
        require(macRecord.deviceId.contentEquals(qr.serverFingerprint))
    }
    check("Kontrol kanalı + 20 ping/pong") {
        val client = NexusClient(a, phone, macRecord, scope, { listOf(address) })
        client.start()
        val c = client.state.filterIsInstance<LinkState.Connected>().first()
        repeat(20) { c.session.ping(); delay(20) }
        var rtt: Long? = null
        while (rtt == null) { rtt = c.session.rttMs.value; delay(50) }
        println("       gidiş-dönüş: $rtt ms")
        client.stop()
    }
    check("Yanlış QR sırrı reddedilir") {
        val next = latestQr(seen - 1).first
        val bad = next.copy(secret = ByteArray(16))
        val r = runCatching { PairingClient(softwareIdentity("x"), phone).pairWithQr(bad, address) }
        require(r.isFailure) { "yanlış sır kabul edildi" }
    }
    check("6 haneli kod ile eşleşme (sunucu otomatik onaylar)") {
        val (_, n) = latestQr(seen); seen = n
        var code = ""
        PairingClient(softwareIdentity("b"), phone).pairWithSas(address) { c, _ -> code = c; true }
        require(code.length == 6)
        delay(300)
        require(log.readLines().any { it == "SAS=$code CI Android" }) { "Mac'teki kod farklı" }
        println("       kod: $code")
    }
    check("Eşleşmemiş cihaz kontrol kanalı açamaz") {
        val stranger = softwareIdentity("stranger")
        val r = runCatching {
            val conn = Connection(Tls.connect(NexusTls.context(stranger) { true }, address))
            Handshake.clientOpen(conn, Handshake.hello(phone, stranger.deviceId, ChannelKind.CHANNEL_KIND_CONTROL))
        }
        require(r.isFailure) { "eşleşmemiş cihaz kabul edildi" }
    }
    println(if (failed) "SONUÇ: KALDI" else "SONUÇ: GEÇTİ")
    exitProcess(if (failed) 1 else 0)
}

private fun softwareIdentity(tag: String): DeviceIdentity {
    val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val subject = X500Name("CN=Nexus ${Fingerprint.id16(Fingerprint.of(kp.public))} $tag")
    val builder = JcaX509v3CertificateBuilder(subject, BigInteger(64, SecureRandom()), Date(1767225600000L), Date(4923331200000L), subject, kp.public)
    val cert = JcaX509CertificateConverter().getCertificate(builder.build(JcaContentSignerBuilder("SHA256withECDSA").build(kp.private)))
    return StaticIdentity(cert, kp.private)
}
