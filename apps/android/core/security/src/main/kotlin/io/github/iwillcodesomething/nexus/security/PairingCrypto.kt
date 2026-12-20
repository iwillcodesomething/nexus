package io.github.iwillcodesomething.nexus.security

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Eşleşme kriptografisi (PROTOCOL §4.4, §4.5). Swift tarafı birebir aynısını uygular;
 * packages/protocol/testvectors/pairing altındaki vektörler ikisini de bağlar.
 */
object PairingCrypto {
    const val QR_CLIENT_LABEL = "nexus-pair-qr-v1/client"
    const val QR_SERVER_LABEL = "nexus-pair-qr-v1/server"
    const val SAS_LABEL = "nexus-pair-sas-v1"
    const val SAS_CONFIRM_LABEL = "nexus-pair-sas-v1/confirm"

    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    // ---------- QR ----------

    fun qrProof(secret: ByteArray, server: Boolean, fpServer: ByteArray, fpClient: ByteArray, clientNonce: ByteArray): ByteArray =
        hmac(secret, (if (server) QR_SERVER_LABEL else QR_CLIENT_LABEL).toByteArray(), fpServer, fpClient, clientNonce)

    // ---------- SAS ----------

    fun generateEphemeral(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    fun commitment(ephPub: ByteArray, nonce: ByteArray): ByteArray = sha256(ephPub, nonce)

    fun transcriptHash(
        fpServer: ByteArray, fpClient: ByteArray, commitment: ByteArray,
        serverEphPub: ByteArray, serverNonce: ByteArray, clientEphPub: ByteArray, clientNonce: ByteArray,
    ): ByteArray = sha256(SAS_LABEL.toByteArray(), fpServer, fpClient, commitment, serverEphPub, serverNonce, clientEphPub, clientNonce)

    class SasKeys(val code: String, val kConfirm: ByteArray)

    fun deriveSas(sharedSecret: ByteArray, transcript: ByteArray): SasKeys {
        val okm = hkdfSha256(ikm = sharedSecret, salt = transcript, info = SAS_LABEL.toByteArray(), length = 36)
        val n = ((okm[0].toLong() and 0xff) shl 24) or ((okm[1].toLong() and 0xff) shl 16) or
            ((okm[2].toLong() and 0xff) shl 8) or (okm[3].toLong() and 0xff)
        val code = (n % 1_000_000).toString().padStart(6, '0')
        return SasKeys(code, okm.copyOfRange(4, 36))
    }

    fun confirmMac(kConfirm: ByteArray, role: String, transcript: ByteArray): ByteArray {
        require(role == "client" || role == "server")
        return hmac(kConfirm, SAS_CONFIRM_LABEL.toByteArray(), role.toByteArray(), transcript)
    }

    fun ecdh(own: KeyPair, peerPublic: ByteArray): ByteArray {
        val peer = decodePoint(peerPublic, (own.public as ECPublicKey).params)
        return KeyAgreement.getInstance("ECDH").run {
            init(own.private)
            doPhase(peer, true)
            generateSecret()
        }
    }

    /** X9.63 sıkıştırılmamış nokta: 0x04 ‖ X(32) ‖ Y(32). */
    fun encodePoint(key: ECPublicKey): ByteArray =
        byteArrayOf(0x04) + key.w.affineX.toFixed32() + key.w.affineY.toFixed32()

    fun decodePoint(bytes: ByteArray, params: ECParameterSpec): ECPublicKey {
        require(bytes.size == 65 && bytes[0] == 0x04.toByte()) { "geçersiz nokta kodlaması" }
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        require(isOnP256(x, y)) { "nokta P-256 eğrisinde değil" }
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params)) as ECPublicKey
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    // ---------- yardımcılar ----------

    private val P = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    private val B = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)

    private fun isOnP256(x: BigInteger, y: BigInteger): Boolean {
        if (x.signum() < 0 || x >= P || y.signum() < 0 || y >= P) return false
        val lhs = y.modPow(BigInteger.TWO, P)
        val rhs = x.modPow(BigInteger.valueOf(3), P).subtract(x.multiply(BigInteger.valueOf(3))).add(B).mod(P)
        return lhs == rhs
    }

    private fun BigInteger.toFixed32(): ByteArray {
        val raw = toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size == 33 && raw[0] == 0.toByte() -> raw.copyOfRange(1, 33)
            raw.size < 32 -> ByteArray(32 - raw.size) + raw
            else -> error("koordinat 32 bayttan uzun")
        }
    }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            parts.forEach { update(it) }
            doFinal()
        }

    /** RFC 5869 HKDF-SHA256. */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmac(salt, ikm)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < length) {
            t = hmac(prk, t, info, byteArrayOf(counter.toByte()))
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            counter++
        }
        return out
    }
}
