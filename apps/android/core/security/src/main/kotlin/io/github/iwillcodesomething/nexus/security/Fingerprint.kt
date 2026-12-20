package io.github.iwillcodesomething.nexus.security

import java.security.MessageDigest
import java.security.PublicKey
import java.security.cert.X509Certificate
import java.util.Base64

/**
 * Cihaz kimliği = SubjectPublicKeyInfo DER'inin SHA-256'sı (PROTOCOL §4.1).
 * Java'da PublicKey.encoded zaten SPKI DER'idir.
 */
object Fingerprint {
    fun of(publicKey: PublicKey): ByteArray = sha256(publicKey.encoded)

    fun of(certificate: X509Certificate): ByteArray = of(certificate.publicKey)

    /** base64url, dolgusuz (43 karakter). */
    fun toBase64Url(id: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(id)

    fun fromBase64Url(text: String): ByteArray = Base64.getUrlDecoder().decode(text)

    /** İlk 8 baytın küçük harf hex'i (mDNS örnek adı ve TXT `id`). */
    fun id16(id: ByteArray): String = id.copyOf(8).toHex()
}

internal fun sha256(vararg parts: ByteArray): ByteArray {
    val md = MessageDigest.getInstance("SHA-256")
    parts.forEach { md.update(it) }
    return md.digest()
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "tek uzunlukta hex" }
    return ByteArray(length / 2) { i -> substring(2 * i, 2 * i + 2).toInt(16).toByte() }
}
