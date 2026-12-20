import CryptoKit
import Foundation
import NexusProtocol
import XCTest
@testable import NexusCore

/// packages/protocol/testvectors ile uyum; Kotlin tarafı aynı dosyaları doğrular.
final class TestVectorsTests: XCTestCase {
    private var dir: URL {
        if let env = ProcessInfo.processInfo.environment["NEXUS_TESTVECTORS"] { return URL(fileURLWithPath: env) }
        var u = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { u.deleteLastPathComponent() } // Tests/NexusCoreTests/x.swift → repo kökü/apps/macos/NexusKit/.. → apps
        return u.deletingLastPathComponent().appendingPathComponent("packages/protocol/testvectors")
    }

    private func load(_ path: String) throws -> [String: String] {
        let data = try Data(contentsOf: dir.appendingPathComponent(path))
        return try JSONSerialization.jsonObject(with: data) as! [String: String]
    }

    private func hex(_ v: [String: String], _ k: String) -> Data { Data(hex: v[k]!)! }

    func testSas() throws {
        let v = try load("pairing/sas.json")
        let a = try P256.KeyAgreement.PrivateKey(rawRepresentation: hex(v, "client_eph_priv"))
        XCTAssertEqual(a.publicKey.x963Representation.hex, v["client_eph_pub"])
        let b = try P256.KeyAgreement.PrivateKey(rawRepresentation: hex(v, "server_eph_priv"))
        let pa = hex(v, "client_eph_pub"), pb = hex(v, "server_eph_pub")
        let na = hex(v, "client_nonce"), nb = hex(v, "server_nonce")
        let c = PairingCrypto.commitment(ephPub: pa, nonce: na)
        XCTAssertEqual(c.hex, v["commitment"])
        let z = try PairingCrypto.ecdh(a, peerX963: pb)
        XCTAssertEqual(z.hex, v["shared_secret"])
        XCTAssertEqual(try PairingCrypto.ecdh(b, peerX963: pa).hex, v["shared_secret"])
        let t = PairingCrypto.transcriptHash(fpServer: hex(v, "fp_server"), fpClient: hex(v, "fp_client"), commitment: c,
                                             serverEphPub: pb, serverNonce: nb, clientEphPub: pa, clientNonce: na)
        XCTAssertEqual(t.hex, v["transcript"])
        let sas = PairingCrypto.deriveSas(sharedSecret: z, transcript: t)
        XCTAssertEqual(sas.code, v["code"])
        XCTAssertEqual(sas.kConfirm.hex, v["k_confirm"])
        XCTAssertEqual(PairingCrypto.confirmMac(kConfirm: sas.kConfirm, role: "client", transcript: t).hex, v["confirm_client"])
        XCTAssertEqual(PairingCrypto.confirmMac(kConfirm: sas.kConfirm, role: "server", transcript: t).hex, v["confirm_server"])
    }

    func testQr() throws {
        let v = try load("pairing/qr.json")
        let args = ["secret", "fp_server", "fp_client", "client_nonce"].map { hex(v, $0) }
        XCTAssertEqual(PairingCrypto.qrProof(secret: args[0], server: false, fpServer: args[1], fpClient: args[2], clientNonce: args[3]).hex, v["proof_client"])
        XCTAssertEqual(PairingCrypto.qrProof(secret: args[0], server: true, fpServer: args[1], fpClient: args[2], clientNonce: args[3]).hex, v["proof_server"])
    }

    func testIdentityFingerprintMatchesJava() throws {
        let v = try load("pairing/identity.json")
        XCTAssertEqual(Fingerprint.deviceID(x963PublicKey: hex(v, "public_key_x963")).hex, v["device_id"])
    }

    func testFrames() throws {
        for name in ["ping", "pong", "hello", "hello_ack", "pair_sas_commit", "goodbye_sleep"] {
            let v = try load("frames/\(name).json")
            let bin = try Data(contentsOf: dir.appendingPathComponent("frames/\(name).bin"))
            XCTAssertEqual(bin.hex, v["frame_hex"], name)
            let env = try FrameCodec.decode(bin)
            XCTAssertEqual(String(env.seq), v["seq"], name)
            XCTAssertEqual(try FrameCodec.encode(env).hex, bin.hex, "yeniden kodlama \(name)")
            switch name {
            case "ping": XCTAssertEqual(String(env.ping.nonce), v["ping.nonce"])
            case "pong": XCTAssertEqual(String(env.replyTo), v["reply_to"])
            case "hello":
                XCTAssertEqual(env.hello.deviceName, v["hello.device_name"])
                XCTAssertEqual(env.hello.deviceID.hex, v["hello.device_id"])
                XCTAssertEqual(env.hello.channel, .control)
                XCTAssertEqual(env.hello.deviceKind, .phone)
            case "hello_ack": XCTAssertTrue(env.helloAck.accepted)
            case "goodbye_sleep": XCTAssertEqual(env.goodbye.reason, .sleep)
            default: break
            }
        }
    }

    func testQrUri() {
        let info = QrPairingInfo(hosts: ["192.168.1.24"], port: 53817, serverFingerprint: Data(repeating: 1, count: 32), secret: Data(repeating: 9, count: 16))
        XCTAssertTrue(info.uri.hasPrefix("nexus://pair?v=1&h=192.168.1.24&p=53817&fp="))
        XCTAssertEqual(PairingCrypto.display("123456"), "123 456")
    }
}
