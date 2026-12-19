package io.github.iwillcodesomething.nexus.security

import java.security.PrivateKey
import java.security.cert.X509Certificate

/**
 * Bu cihazın uzun ömürlü kimliği: P-256 anahtar + kendi imzalı sertifika.
 * Android'de anahtar Keystore'da durur (bkz. app modülündeki KeystoreIdentity);
 * JVM testleri ve uçtan uca test aracı yazılımsal bir uygulama kullanır.
 */
interface DeviceIdentity {
    val certificate: X509Certificate
    val privateKey: PrivateKey

    val deviceId: ByteArray get() = Fingerprint.of(certificate)
}

class StaticIdentity(
    override val certificate: X509Certificate,
    override val privateKey: PrivateKey,
) : DeviceIdentity
