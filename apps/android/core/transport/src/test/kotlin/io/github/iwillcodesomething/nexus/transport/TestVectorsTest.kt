package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.security.PairingCrypto
import io.github.iwillcodesomething.nexus.security.hexToBytes
import io.github.iwillcodesomething.nexus.security.toHex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.interfaces.ECPublicKey
import java.security.spec.ECPrivateKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals

/** packages/protocol/testvectors ile uyum. Swift tarafı aynı dosyaları kullanır. */
class TestVectorsTest {
    private val dir = File(System.getProperty("nexus.testvectors"))
    private fun load(path: String): Map<String, String> =
        (Json.parseToJsonElement(File(dir, path).readText()) as JsonObject).mapValues { it.value.jsonPrimitive.content }

    private fun keyPair(privHex: String, pubHex: String): KeyPair {
        val params = (PairingCrypto.generateEphemeral().public as ECPublicKey).params
        val pub = PairingCrypto.decodePoint(pubHex.hexToBytes(), params)
        val priv = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(1, privHex.hexToBytes()), params))
        return KeyPair(pub, priv)
    }

    @Test fun sas() {
        val v = load("pairing/sas.json")
        val a = keyPair(v.getValue("client_eph_priv"), v.getValue("client_eph_pub"))
        val pa = v.getValue("client_eph_pub").hexToBytes()
        val pb = v.getValue("server_eph_pub").hexToBytes()
        val na = v.getValue("client_nonce").hexToBytes()
        val nb = v.getValue("server_nonce").hexToBytes()
        val c = PairingCrypto.commitment(pa, na)
        assertEquals(v["commitment"], c.toHex())
        val z = PairingCrypto.ecdh(a, pb)
        assertEquals(v["shared_secret"], z.toHex())
        val b = keyPair(v.getValue("server_eph_priv"), v.getValue("server_eph_pub"))
        assertEquals(v["shared_secret"], PairingCrypto.ecdh(b, pa).toHex())
        val t = PairingCrypto.transcriptHash(v.getValue("fp_server").hexToBytes(), v.getValue("fp_client").hexToBytes(), c, pb, nb, pa, na)
        assertEquals(v["transcript"], t.toHex())
        val sas = PairingCrypto.deriveSas(z, t)
        assertEquals(v["code"], sas.code)
        assertEquals(v["k_confirm"], sas.kConfirm.toHex())
        assertEquals(v["confirm_client"], PairingCrypto.confirmMac(sas.kConfirm, "client", t).toHex())
        assertEquals(v["confirm_server"], PairingCrypto.confirmMac(sas.kConfirm, "server", t).toHex())
    }

    @Test fun qr() {
        val v = load("pairing/qr.json")
        val args = listOf("secret", "fp_server", "fp_client", "client_nonce").map { v.getValue(it).hexToBytes() }
        assertEquals(v["proof_client"], PairingCrypto.qrProof(args[0], false, args[1], args[2], args[3]).toHex())
        assertEquals(v["proof_server"], PairingCrypto.qrProof(args[0], true, args[1], args[2], args[3]).toHex())
    }

    @Test fun framesDecodeAndReencode() {
        val names = File(dir, "frames").listFiles { f -> f.name.endsWith(".bin") }!!.map { it.nameWithoutExtension }
        assertEquals(6, names.size)
        for (name in names) {
            val bin = File(dir, "frames/$name.bin").readBytes()
            val v = load("frames/$name.json")
            assertEquals(v["frame_hex"], bin.toHex(), name)
            val env = FrameCodec.read(DataInputStream(ByteArrayInputStream(bin)))!!
            assertEquals(v["seq"], env.seq.toString(), name)
            assertEquals(bin.toHex(), FrameCodec.encode(env).toHex(), "yeniden kodlama $name")
            when (name) {
                "ping" -> assertEquals(v["ping.nonce"], env.ping!!.nonce.toString())
                "hello" -> {
                    assertEquals(v["hello.device_name"], env.hello!!.device_name)
                    assertEquals(v["hello.device_id"], env.hello!!.device_id.hex())
                }
                "hello_ack" -> assertEquals(v["hello_ack.device_name"], env.hello_ack!!.device_name)
            }
        }
    }
}
