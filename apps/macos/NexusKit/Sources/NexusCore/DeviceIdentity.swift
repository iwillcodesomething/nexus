import CryptoKit
import Foundation
import Security
import SwiftASN1
import X509

/// Bu Mac'in uzun ömürlü kimliği: login keychain'de P-256 anahtar + kendi imzalı sertifika (PROTOCOL §4.1, DECISIONS K-07).
public final class DeviceIdentity {
    public let secIdentity: SecIdentity
    public let certificate: SecCertificate
    public let deviceID: Data

    public static let defaultLabel = "io.github.iwillcodesomething.nexus.identity"

    init(secIdentity: SecIdentity, certificate: SecCertificate) throws {
        self.secIdentity = secIdentity
        self.certificate = certificate
        guard let id = Fingerprint.deviceID(certificate: certificate) else { throw NexusError.identity("sertifika anahtarı okunamadı") }
        self.deviceID = id
    }

    public var id16: String { Fingerprint.id16(deviceID) }

    public static func loadOrCreate(label: String = defaultLabel) throws -> DeviceIdentity {
        if let existing = try load(label: label) { return existing }
        return try create(label: label)
    }

    public static func load(label: String) throws -> DeviceIdentity? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrLabel as String: label,
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let cert = item else { throw NexusError.identity("keychain okuma hatası \(status)") }
        let certificate = cert as! SecCertificate
        var identity: SecIdentity?
        let s2 = SecIdentityCreateWithCertificate(nil, certificate, &identity)
        guard s2 == errSecSuccess, let identity else { return nil }
        return try DeviceIdentity(secIdentity: identity, certificate: certificate)
    }

    public static func create(label: String) throws -> DeviceIdentity {
        var error: Unmanaged<CFError>?
        let keyAttrs: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrLabel as String: label,
                kSecAttrApplicationTag as String: Data(label.utf8),
            ],
        ]
        guard let privateKey = SecKeyCreateRandomKey(keyAttrs as CFDictionary, &error),
              let publicKey = SecKeyCopyPublicKey(privateKey),
              let pubX963 = SecKeyCopyExternalRepresentation(publicKey, &error) as Data? else {
            throw NexusError.identity("anahtar üretilemedi: \(String(describing: error?.takeRetainedValue()))")
        }
        let id16 = Fingerprint.id16(Fingerprint.deviceID(x963PublicKey: pubX963))
        let name = try DistinguishedName { CommonName("Nexus \(id16)") }
        let start = Date(timeIntervalSince1970: 1_767_225_600) // 2026-01-01
        let end = Date(timeIntervalSince1970: 4_923_331_200)   // 2126-01-01
        let cert = try Certificate(
            version: .v3,
            serialNumber: Certificate.SerialNumber(),
            publicKey: Certificate.PublicKey(try P256.Signing.PublicKey(x963Representation: pubX963)),
            notValidBefore: start,
            notValidAfter: end,
            issuer: name,
            subject: name,
            signatureAlgorithm: .ecdsaWithSHA256,
            extensions: try Certificate.Extensions { KeyUsage(digitalSignature: true) },
            issuerPrivateKey: try Certificate.PrivateKey(privateKey)
        )
        var serializer = DER.Serializer()
        try serializer.serialize(cert)
        guard let secCert = SecCertificateCreateWithData(nil, Data(serializer.serializedBytes) as CFData) else {
            throw NexusError.identity("sertifika oluşturulamadı")
        }
        let add: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecValueRef as String: secCert,
            kSecAttrLabel as String: label,
        ]
        let status = SecItemAdd(add as CFDictionary, nil)
        guard status == errSecSuccess || status == errSecDuplicateItem else { throw NexusError.identity("sertifika kaydedilemedi \(status)") }
        var identity: SecIdentity?
        guard SecIdentityCreateWithCertificate(nil, secCert, &identity) == errSecSuccess, let identity else {
            throw NexusError.identity("kimlik oluşturulamadı")
        }
        return try DeviceIdentity(secIdentity: identity, certificate: secCert)
    }

    /// Yalnız testler için: anahtarı ve sertifikayı keychain'den sil.
    public static func delete(label: String) {
        SecItemDelete([kSecClass as String: kSecClassCertificate, kSecAttrLabel as String: label] as CFDictionary)
        SecItemDelete([kSecClass as String: kSecClassKey, kSecAttrApplicationTag as String: Data(label.utf8)] as CFDictionary)
    }
}

public enum NexusError: Error, CustomStringConvertible {
    case identity(String)
    case protocolError(String)

    public var description: String {
        switch self {
        case .identity(let s): return "kimlik: \(s)"
        case .protocolError(let s): return "protokol: \(s)"
        }
    }
}
