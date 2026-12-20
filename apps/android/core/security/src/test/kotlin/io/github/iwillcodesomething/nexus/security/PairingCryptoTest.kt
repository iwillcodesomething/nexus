package io.github.iwillcodesomething.nexus.security

import java.security.interfaces.ECPublicKey
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class PairingCryptoTest {
    @Test fun hkdfRfc5869Case1() {
        val okm = PairingCrypto.hkdfSha256(
            ikm = "0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b".hexToBytes(),
            salt = "000102030405060708090a0b0c".hexToBytes(),
            info = "f0f1f2f3f4f5f6f7f8f9".hexToBytes(),
            length = 42,
        )
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", okm.toHex())
    }

    @Test fun ecdhAgreesAndSasMatches() {
        val a = PairingCrypto.generateEphemeral()
        val b = PairingCrypto.generateEphemeral()
        val pa = PairingCrypto.encodePoint(a.public as ECPublicKey)
        val pb = PairingCrypto.encodePoint(b.public as ECPublicKey)
        assertEquals(65, pa.size)
        val z1 = PairingCrypto.ecdh(a, pb)
        val z2 = PairingCrypto.ecdh(b, pa)
        assertContentEquals(z1, z2)
        val t = ByteArray(32) { 7 }
        val s1 = PairingCrypto.deriveSas(z1, t)
        val s2 = PairingCrypto.deriveSas(z2, t)
        assertEquals(s1.code, s2.code)
        assertEquals(6, s1.code.length)
        assertNotEquals(s1.code, PairingCrypto.deriveSas(z1, ByteArray(32) { 8 }).code)
    }

    @Test fun rejectsPointOffCurve() {
        val a = PairingCrypto.generateEphemeral()
        val bad = PairingCrypto.encodePoint(PairingCrypto.generateEphemeral().public as ECPublicKey).also { it[64] = (it[64] + 1).toByte() }
        assertFailsWith<IllegalArgumentException> { PairingCrypto.ecdh(a, bad) }
    }

    @Test fun qrUriRoundTrip() {
        val info = QrPairingInfo(listOf("192.168.1.24", "fe80::1"), 53817, ByteArray(32) { it.toByte() }, ByteArray(16) { 9 })
        assertEquals(info, QrPairingInfo.parse(info.toUri()))
        assertFailsWith<IllegalArgumentException> { QrPairingInfo.parse("https://example.com") }
    }

    @Test fun fingerprintIsSpkiSha256() {
        val id = TestIdentities.create()
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(id.certificate.publicKey.encoded)
        assertContentEquals(expected, id.deviceId)
        assertEquals(43, Fingerprint.toBase64Url(id.deviceId).length)
    }

    @Test fun filePeerStorePersists() {
        val f = java.io.File.createTempFile("peers", ".txt").also { it.delete() }
        val rec = PeerRecord(ByteArray(32) { 3 }, "Ekrem'in Mac'i", 1, 123L)
        FilePeerStore(f).put(rec)
        assertEquals(listOf(rec), FilePeerStore(f).all())
        FilePeerStore(f).remove(rec.deviceId)
        assertEquals(emptyList(), FilePeerStore(f).all())
    }
}
