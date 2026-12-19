import Foundation
import Network
import Security

/// TLS 1.3 + karşılıklı sertifika + parmak izi sabitleme (PROTOCOL §4.2).
enum NexusTLS {
    static let alpn = "nexus/1"

    /// [accept] karşı yaprak sertifikanın cihaz kimliğini alır.
    static func parameters(identity: DeviceIdentity, queue: DispatchQueue, accept: @escaping (Data) -> Bool) -> NWParameters {
        let tls = NWProtocolTLS.Options()
        let sec = tls.securityProtocolOptions
        sec_protocol_options_set_min_tls_protocol_version(sec, .TLSv13)
        sec_protocol_options_set_max_tls_protocol_version(sec, .TLSv13)
        sec_protocol_options_add_tls_application_protocol(sec, alpn)
        if let local = sec_identity_create(identity.secIdentity) {
            sec_protocol_options_set_local_identity(sec, local)
        }
        sec_protocol_options_set_peer_authentication_required(sec, true)
        sec_protocol_options_set_verify_block(sec, { _, trust, complete in
            let secTrust = sec_trust_copy_ref(trust).takeRetainedValue()
            guard let chain = SecTrustCopyCertificateChain(secTrust) as? [SecCertificate],
                  let leaf = chain.first,
                  let id = Fingerprint.deviceID(certificate: leaf) else { complete(false); return }
            complete(accept(id))
        }, queue)

        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        tcp.enableKeepalive = true
        tcp.keepaliveIdle = 60

        let params = NWParameters(tls: tls, tcp: tcp)
        params.includePeerToPeer = false
        let framer = NWProtocolFramer.Options(definition: NexusFramer.definition)
        params.defaultProtocolStack.applicationProtocols.insert(framer, at: 0)
        return params
    }

    /// Bağlantı hazır olduktan sonra TLS'te görülen karşı sertifikanın kimliği.
    static func peerID(of connection: NWConnection) -> Data? {
        guard let meta = connection.metadata(definition: NWProtocolTLS.definition) as? NWProtocolTLS.Metadata else { return nil }
        var result: Data?
        sec_protocol_metadata_access_peer_certificate_chain(meta.securityProtocolMetadata) { cert in
            if result == nil {
                let secCert = sec_certificate_copy_ref(cert).takeRetainedValue()
                result = Fingerprint.deviceID(certificate: secCert)
            }
        }
        return result
    }
}
