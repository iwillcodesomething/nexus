package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.security.DeviceIdentity
import io.github.iwillcodesomething.nexus.security.Fingerprint
import io.github.iwillcodesomething.nexus.security.StaticIdentity

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Date

/** Testler için yazılımsal P-256 kimlik (Android'de bu işi Keystore yapar). */
object TestIdentities {
    fun create(name: String = "test"): DeviceIdentity {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val id16 = Fingerprint.id16(Fingerprint.of(kp.public))
        val subject = X500Name("CN=Nexus $id16 $name")
        val builder = JcaX509v3CertificateBuilder(
            subject, BigInteger(64, java.security.SecureRandom()),
            Date(1767225600000L), Date(4923331200000L), subject, kp.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withECDSA").build(kp.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        return StaticIdentity(cert, kp.private)
    }
}
