package io.github.iwillcodesomething.nexus.tools

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.DeviceKind
import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.protocol.v1.Goodbye
import io.github.iwillcodesomething.nexus.protocol.v1.GoodbyeReason
import io.github.iwillcodesomething.nexus.protocol.v1.Hello
import io.github.iwillcodesomething.nexus.protocol.v1.HelloAck
import io.github.iwillcodesomething.nexus.protocol.v1.Module
import io.github.iwillcodesomething.nexus.protocol.v1.ModuleCapability
import io.github.iwillcodesomething.nexus.protocol.v1.PairSasCommit
import io.github.iwillcodesomething.nexus.protocol.v1.Ping
import io.github.iwillcodesomething.nexus.protocol.v1.Pong
import io.github.iwillcodesomething.nexus.protocol.v1.ProtocolVersion
import io.github.iwillcodesomething.nexus.security.PairingCrypto
import io.github.iwillcodesomething.nexus.security.toHex
import io.github.iwillcodesomething.nexus.transport.FrameCodec
import okio.ByteString.Companion.toByteString
import java.io.File
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey

/**
 * Kotlin ve Swift'in bayt bayt aynı sonucu üretmesi gereken sabit girdiler (PROTOCOL §12).
 * Anahtarlar bir kez rastgele üretilir ve dosyaya yazılır; testler dosyadaki değerleri kullanır.
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "packages/protocol/testvectors")
    File(out, "pairing").mkdirs()
    File(out, "frames").mkdirs()

    val fpServer = ByteArray(32) { (0xA0 + it).toByte() }
    val fpClient = ByteArray(32) { (0x10 + it).toByte() }

    // ---- SAS ----
    val a = PairingCrypto.generateEphemeral()
    val b = PairingCrypto.generateEphemeral()
    val pa = PairingCrypto.encodePoint(a.public as ECPublicKey)
    val pb = PairingCrypto.encodePoint(b.public as ECPublicKey)
    val na = ByteArray(32) { (it * 3).toByte() }
    val nb = ByteArray(32) { (255 - it).toByte() }
    val c = PairingCrypto.commitment(pa, na)
    val z = PairingCrypto.ecdh(a, pb)
    val t = PairingCrypto.transcriptHash(fpServer, fpClient, c, pb, nb, pa, na)
    val sas = PairingCrypto.deriveSas(z, t)
    File(out, "pairing/sas.json").writeText(json(
        "description" to "PROTOCOL §4.5. Özel anahtarlar 32 baytlık büyük-endian skalerdir.",
        "fp_server" to fpServer.toHex(),
        "fp_client" to fpClient.toHex(),
        "client_eph_priv" to (a.private as ECPrivateKey).s.fixed32().toHex(),
        "client_eph_pub" to pa.toHex(),
        "client_nonce" to na.toHex(),
        "server_eph_priv" to (b.private as ECPrivateKey).s.fixed32().toHex(),
        "server_eph_pub" to pb.toHex(),
        "server_nonce" to nb.toHex(),
        "commitment" to c.toHex(),
        "shared_secret" to z.toHex(),
        "transcript" to t.toHex(),
        "code" to sas.code,
        "k_confirm" to sas.kConfirm.toHex(),
        "confirm_client" to PairingCrypto.confirmMac(sas.kConfirm, "client", t).toHex(),
        "confirm_server" to PairingCrypto.confirmMac(sas.kConfirm, "server", t).toHex(),
    ))

    // ---- Kimlik parmak izi (Swift SPKI'yi X9.63 noktadan kurar; Java PublicKey.encoded kullanır) ----
    File(out, "pairing/identity.json").writeText(json(
        "description" to "PROTOCOL §4.1: device_id = SHA-256(SPKI DER)",
        "public_key_x963" to pa.toHex(),
        "spki_der" to a.public.encoded.toHex(),
        "device_id" to io.github.iwillcodesomething.nexus.security.Fingerprint.of(a.public).toHex(),
    ))

    // ---- QR ----
    val secret = ByteArray(16) { (0x55 xor it).toByte() }
    val cn = ByteArray(32) { (it + 1).toByte() }
    File(out, "pairing/qr.json").writeText(json(
        "description" to "PROTOCOL §4.4",
        "secret" to secret.toHex(),
        "fp_server" to fpServer.toHex(),
        "fp_client" to fpClient.toHex(),
        "client_nonce" to cn.toHex(),
        "proof_client" to PairingCrypto.qrProof(secret, false, fpServer, fpClient, cn).toHex(),
        "proof_server" to PairingCrypto.qrProof(secret, true, fpServer, fpClient, cn).toHex(),
    ))

    // ---- Çerçeveler ----
    fun frame(name: String, env: Envelope, expect: Map<String, String>) {
        File(out, "frames/$name.bin").writeBytes(FrameCodec.encode(env))
        File(out, "frames/$name.json").writeText(json(*(listOf("frame_hex" to FrameCodec.encode(env).toHex()) + expect.toList()).toTypedArray()))
    }
    frame("ping", Envelope(seq = 7, sent_at_ms = 1_766_000_000_000, ping = Ping(nonce = 1234567890123L)),
        mapOf("seq" to "7", "sent_at_ms" to "1766000000000", "ping.nonce" to "1234567890123"))
    frame("pong", Envelope(seq = 8, reply_to = 7, pong = Pong(nonce = 1234567890123L)),
        mapOf("seq" to "8", "reply_to" to "7", "pong.nonce" to "1234567890123"))
    frame("hello", Envelope(seq = 1, hello = Hello(
        version = ProtocolVersion(1, 0), device_id = fpClient.toByteString(), device_name = "Ekrem'in S25+ ğüşıöç",
        device_kind = DeviceKind.DEVICE_KIND_PHONE, app_version = "0.1.0 (1)",
        capabilities = listOf(ModuleCapability(Module.MODULE_CORE, 1)), heartbeat_interval_ms = 30_000,
        channel = ChannelKind.CHANNEL_KIND_CONTROL)),
        mapOf("seq" to "1", "hello.version.major" to "1", "hello.device_id" to fpClient.toHex(),
            "hello.device_name" to "Ekrem'in S25+ ğüşıöç", "hello.device_kind" to "2", "hello.heartbeat_interval_ms" to "30000",
            "hello.channel" to "1", "hello.capabilities.count" to "1"))
    frame("hello_ack", Envelope(seq = 1, hello_ack = HelloAck(accepted = true, version = ProtocolVersion(1, 0),
        device_id = fpServer.toByteString(), device_name = "MacBook Air", device_kind = DeviceKind.DEVICE_KIND_MAC,
        app_version = "0.1.0 (1)", capabilities = listOf(ModuleCapability(Module.MODULE_CORE, 1)),
        heartbeat_interval_ms = 30_000, session_id = ByteArray(16) { 1 }.toByteString())),
        mapOf("seq" to "1", "hello_ack.accepted" to "true", "hello_ack.device_id" to fpServer.toHex(),
            "hello_ack.device_name" to "MacBook Air", "hello_ack.device_kind" to "1", "hello_ack.heartbeat_interval_ms" to "30000"))
    frame("pair_sas_commit", Envelope(seq = 2, pair_sas_commit = PairSasCommit(c.toByteString())),
        mapOf("seq" to "2", "pair_sas_commit.commitment" to c.toHex()))
    frame("goodbye_sleep", Envelope(seq = 99, goodbye = Goodbye(GoodbyeReason.GOODBYE_REASON_SLEEP)),
        mapOf("seq" to "99", "goodbye.reason" to "2"))
    println("Vektörler yazıldı: ${out.absolutePath}")
}

private fun java.math.BigInteger.fixed32(): ByteArray {
    val raw = toByteArray()
    return when {
        raw.size == 32 -> raw
        raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
        else -> ByteArray(32 - raw.size) + raw
    }
}

private fun json(vararg pairs: Pair<String, String>): String =
    pairs.joinToString(",\n", "{\n", "\n}\n") { (k, v) -> "  \"$k\": \"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
