import CryptoKit
import Foundation
import Network
import NexusProtocol

/// Bu Mac'in tanıtım bilgileri.
public struct LocalDevice {
    public var name: String
    public var appVersion: String
    public var heartbeatIntervalMs: UInt32 = 30_000
    public init(name: String, appVersion: String) { self.name = name; self.appVersion = appVersion }
}

/// Arayüze bildirilen olaylar (ana kuyrukta çağrılır).
public struct NexusServerEvents {
    public var listening: (UInt16) -> Void = { _ in }
    public var paired: (PeerRecord) -> Void = { _ in }
    public var pairingFailed: (String) -> Void = { _ in }
    /// 6 haneli kodu göster; kullanıcı "Aynı" derse reply(true).
    public var confirmSas: (_ code: String, _ peerName: String, _ reply: @escaping (Bool) -> Void) -> Void = { _, _, reply in reply(false) }
    public var sessionsChanged: ([ControlSession]) -> Void = { _ in }
    public var log: (String) -> Void = { _ in }
    public init() {}
}

/// Dinleyen taraf (Faz 1'de Mac). Kotlin'deki NexusServer ile aynı kurallar.
public final class NexusServer {
    public let identity: DeviceIdentity
    public let peers: PeerStore
    public private(set) var local: LocalDevice
    public var events: NexusServerEvents
    public private(set) var port: UInt16 = 0

    let queue = DispatchQueue(label: "io.github.iwillcodesomething.nexus.server")
    private var listener: NWListener?
    private var window: (secret: Data, expires: Date, used: Bool)?
    private var failures = 0
    private var lockedUntil = Date.distantPast
    private var sessions: [String: ControlSession] = [:]
    private var inbound: [ObjectIdentifier: Inbound] = [:]

    public init(identity: DeviceIdentity, peers: PeerStore, local: LocalDevice, events: NexusServerEvents = NexusServerEvents()) {
        self.identity = identity
        self.peers = peers
        self.local = local
        self.events = events
    }

    private var pairingOpen: Bool {
        guard let w = window else { return false }
        return !w.used && Date() < w.expires && Date() >= lockedUntil
    }

    // MARK: - Dinleme ve Bonjour

    public func start(port requested: UInt16 = 0) throws {
        let params = NexusTLS.parameters(identity: identity, queue: queue) { [weak self] id in
            guard let self else { return false }
            return self.pairingOpen || self.peers.isTrusted(id)
        }
        let listener = try NWListener(using: params, on: requested == 0 ? .any : NWEndpoint.Port(rawValue: requested)!)
        listener.service = service()
        listener.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                self.port = listener.port?.rawValue ?? 0
                let p = self.port
                DispatchQueue.main.async { self.events.listening(p) }
            case .failed(let e):
                self.emitLog("dinleyici hatası: \(e)")
            default: break
            }
        }
        listener.newConnectionHandler = { [weak self] c in self?.accept(c) }
        listener.start(queue: queue)
        self.listener = listener
    }

    private func service() -> NWListener.Service {
        var txt = NWTXTRecord()
        txt["v"] = "1"
        txt["id"] = identity.id16
        txt["k"] = "mac"
        if pairingOpen { txt["pm"] = "1" }
        return NWListener.Service(name: "Nexus-\(identity.id16)", type: "_nexus._tcp", domain: nil, txtRecord: txt)
    }

    public func stop() {
        queue.sync {
            sessions.values.forEach { $0.close(reason: .shutdown) }
            listener?.cancel()
        }
    }

    /// Mac uykuya girerken (NSWorkspace.willSleepNotification).
    public func willSleep() {
        queue.sync { sessions.values.forEach { $0.close(reason: .sleep) } }
    }

    // MARK: - Eşleşme penceresi

    /// "Yeni cihaz eşle": QR bilgisini döndürür, 120 sn geçerli.
    public func openPairing(hosts: [String]) -> QrPairingInfo {
        queue.sync {
            let secret = Data.random(16)
            window = (secret, Date().addingTimeInterval(120), false)
            listener?.service = service()
            return QrPairingInfo(hosts: hosts, port: port, serverFingerprint: identity.deviceID, secret: secret)
        }
    }

    public func closePairing() {
        queue.async { self.window = nil; self.listener?.service = self.service() }
    }

    public func unpair(_ id: Data) {
        queue.async {
            self.peers.remove(id)
            if let s = self.sessions.removeValue(forKey: id.base64URL) {
                var e = NxEnvelope(); e.unpair = NxUnpair()
                s.send(e)
                s.close(reason: .unpaired)
            }
            self.publishSessions()
        }
    }

    // MARK: - Gelen bağlantılar

    private func accept(_ nw: NWConnection) {
        let conn = PeerConnection(nw, queue: queue)
        let state = Inbound(conn: conn)
        let key = ObjectIdentifier(state)
        inbound[key] = state
        conn.onEnvelope = { [weak self] env in self?.handle(env, state) }
        conn.onClose = { [weak self] _ in self?.inbound.removeValue(forKey: key) }
        conn.start {}
        // Hello 5 sn içinde gelmezse kapat.
        queue.asyncAfter(deadline: .now() + 5) { if case .awaitingHello = state.phase { conn.close() } }
    }

    private final class Inbound {
        enum Phase {
            case awaitingHello
            case pairingStart
            case sasAwaitReveal(commitment: Data, eph: P256.KeyAgreement.PrivateKey, serverPub: Data, serverNonce: Data)
            case sasAwaitConfirm(transcript: Data, keys: PairingCrypto.SasKeys)
            case control
            case done
        }
        let conn: PeerConnection
        var phase: Phase = .awaitingHello
        var peerName = ""
        var peerKind = 0
        var localDecision: Bool?
        var clientConfirm: NxPairSasConfirm?
        init(conn: PeerConnection) { self.conn = conn }
    }

    private func handle(_ env: NxEnvelope, _ s: Inbound) {
        if case .control = s.phase { return } // kontrol oturumu kendi işleyicisini kullanır
        if case .pairAbort(let a) = env.body { fail(s, "karşı taraf iptal etti (\(a.reason))", counts: false); return }
        switch (s.phase, env.body) {
        case (.awaitingHello, .hello(let h)):
            guard h.deviceID == s.conn.peerID else { s.conn.close(); return }
            s.peerName = h.deviceName
            s.peerKind = h.deviceKind.rawValue
            switch h.channel {
            case .pairing:
                guard pairingOpen else {
                    s.conn.send(reject(Date() < lockedUntil ? .rateLimited : .notPaired, "eşleşme modu kapalı"))
                    s.conn.close(); return
                }
                s.conn.send(ack(for: h))
                s.phase = .pairingStart
            case .control:
                guard peers.isTrusted(s.conn.peerID) else {
                    s.conn.send(reject(.notPaired, "eşleşmemiş")); s.conn.close(); return
                }
                let a = ack(for: h)
                s.conn.send(a)
                guard a.helloAck.accepted else { s.conn.close(); return }
                s.phase = .control
                startControl(s, interval: TimeInterval(a.helloAck.heartbeatIntervalMs) / 1000)
            default:
                s.conn.send(reject(.unsupportedModule, "kanal desteklenmiyor")); s.conn.close()
            }

        case (.pairingStart, .pairQrRequest(let r)):
            guard let w = window, pairingOpen else { fail(s, "eşleşme süresi doldu"); return }
            let expected = PairingCrypto.qrProof(secret: w.secret, server: false, fpServer: identity.deviceID, fpClient: s.conn.peerID, clientNonce: r.clientNonce)
            guard constantTimeEquals(expected, r.proof) else {
                var e = NxEnvelope()
                e.pairQrResponse = NxPairQrResponse.with { $0.ok = false; $0.error = NxError.with { $0.code = .pairingFailed } }
                s.conn.send(e)
                fail(s, "QR kanıtı geçersiz"); return
            }
            var resp = NxEnvelope()
            resp.pairQrResponse = NxPairQrResponse.with {
                $0.ok = true
                $0.proof = PairingCrypto.qrProof(secret: w.secret, server: true, fpServer: identity.deviceID, fpClient: s.conn.peerID, clientNonce: r.clientNonce)
            }
            s.conn.send(resp)
            succeed(s)

        case (.pairingStart, .pairSasCommit(let c)):
            let eph = P256.KeyAgreement.PrivateKey()
            let pub = eph.publicKey.x963Representation
            let nonce = Data.random(32)
            var e = NxEnvelope()
            e.pairSasKey = NxPairSasKey.with { $0.serverEphPub = pub; $0.serverNonce = nonce }
            s.conn.send(e)
            s.phase = .sasAwaitReveal(commitment: c.commitment, eph: eph, serverPub: pub, serverNonce: nonce)

        case (.sasAwaitReveal(let commitment, let eph, let serverPub, let serverNonce), .pairSasReveal(let r)):
            guard constantTimeEquals(PairingCrypto.commitment(ephPub: r.clientEphPub, nonce: r.clientNonce), commitment) else {
                sendAbort(s, .pairingFailed); fail(s, "taahhüt uyuşmuyor"); return
            }
            guard let z = try? PairingCrypto.ecdh(eph, peerX963: r.clientEphPub) else { sendAbort(s, .malformed); fail(s, "geçersiz anahtar"); return }
            let t = PairingCrypto.transcriptHash(fpServer: identity.deviceID, fpClient: s.conn.peerID, commitment: commitment,
                                                 serverEphPub: serverPub, serverNonce: serverNonce,
                                                 clientEphPub: r.clientEphPub, clientNonce: r.clientNonce)
            let keys = PairingCrypto.deriveSas(sharedSecret: z, transcript: t)
            s.phase = .sasAwaitConfirm(transcript: t, keys: keys)
            let name = s.peerName
            DispatchQueue.main.async {
                self.events.confirmSas(keys.code, name) { ok in
                    self.queue.async { s.localDecision = ok; self.finishSas(s) }
                }
            }

        case (.sasAwaitConfirm, .pairSasConfirm(let c)):
            s.clientConfirm = c
            finishSas(s)

        default:
            fail(s, "beklenmeyen mesaj")
        }
    }

    private func finishSas(_ s: Inbound) {
        guard case .sasAwaitConfirm(let t, let keys) = s.phase, let decision = s.localDecision, let client = s.clientConfirm else { return }
        var e = NxEnvelope()
        e.pairSasConfirm = NxPairSasConfirm.with {
            $0.userConfirmed = decision
            $0.confirmMac = PairingCrypto.confirmMac(kConfirm: keys.kConfirm, role: "server", transcript: t)
        }
        s.conn.send(e)
        let macOK = constantTimeEquals(PairingCrypto.confirmMac(kConfirm: keys.kConfirm, role: "client", transcript: t), client.confirmMac)
        if decision && client.userConfirmed && macOK {
            succeed(s)
        } else {
            var r = NxEnvelope()
            r.pairResult = NxPairResult.with { $0.paired = false; $0.error = NxError.with { $0.code = .pairingFailed } }
            s.conn.send(r)
            fail(s, macOK ? "kod onaylanmadı" : "doğrulama kodu uyuşmuyor", counts: !macOK)
        }
    }

    private func succeed(_ s: Inbound) {
        var r = NxEnvelope()
        r.pairResult = NxPairResult.with { $0.paired = true }
        s.conn.send(r)
        let record = PeerRecord(deviceID: s.conn.peerID, name: s.peerName, kind: s.peerKind, pairedAt: Date(), lastSeen: nil)
        peers.put(record)
        window?.used = true
        window = nil
        failures = 0
        listener?.service = service()
        s.phase = .done
        queue.asyncAfter(deadline: .now() + 0.5) { s.conn.close() }
        DispatchQueue.main.async { self.events.paired(record) }
    }

    private func fail(_ s: Inbound, _ why: String, counts: Bool = true) {
        if counts {
            failures += 1
            if failures >= 3 { lockedUntil = Date().addingTimeInterval(60); failures = 0 }
        }
        s.phase = .done
        s.conn.close()
        DispatchQueue.main.async { self.events.pairingFailed(why) }
    }

    private func sendAbort(_ s: Inbound, _ code: NxErrorCode) {
        var e = NxEnvelope()
        e.pairAbort = NxPairAbort.with { $0.reason = code }
        s.conn.send(e)
    }

    private func startControl(_ s: Inbound, interval: TimeInterval) {
        let id = s.conn.peerID
        let key = id.base64URL
        // Çift bağlantı (PROTOCOL §5.4): Faz 1'de yeni bağlantı kazanır.
        sessions.removeValue(forKey: key)?.close(reason: .replaced)
        let record = peers.find(id) ?? PeerRecord(deviceID: id, name: s.peerName, kind: s.peerKind, pairedAt: Date(), lastSeen: nil)
        peers.touch(id)
        inbound.removeValue(forKey: ObjectIdentifier(s))
        let session = ControlSession(connection: s.conn, peer: record, heartbeatInterval: interval, queue: queue)
        session.onChange = { [weak self] in self?.publishSessions() }
        session.onClosed = { [weak self, weak session] why in
            guard let self, let session else { return }
            if self.sessions[key] === session { self.sessions.removeValue(forKey: key) }
            self.emitLog("\(record.name) bağlantısı kapandı: \(why)")
            self.publishSessions()
        }
        session.onEnvelope = { [weak self] env in
            if case .unpair = env.body { self?.peers.remove(id); self?.emitLog("\(record.name) eşleşmeyi kaldırdı") }
        }
        sessions[key] = session
        session.start()
        session.ping()
        publishSessions()
    }

    private func publishSessions() {
        let list = Array(sessions.values)
        DispatchQueue.main.async { self.events.sessionsChanged(list) }
    }

    private func emitLog(_ s: String) { DispatchQueue.main.async { self.events.log(s) } }

    private func ack(for hello: NxHello) -> NxEnvelope {
        var e = NxEnvelope()
        guard hello.version.major == 1 else { return reject(.unsupportedVersion, "major \(hello.version.major)") }
        let theirs = Dictionary(hello.capabilities.map { ($0.module, $0.version) }, uniquingKeysWith: { a, _ in a })
        let mine: [NxModuleCapability] = [NxModuleCapability.with { $0.module = .core; $0.version = 1 }]
        let common = mine.compactMap { m -> NxModuleCapability? in
            guard let v = theirs[m.module] else { return nil }
            return NxModuleCapability.with { $0.module = m.module; $0.version = min(v, m.version) }
        }
        let interval = min(max(max(hello.heartbeatIntervalMs, local.heartbeatIntervalMs), 10_000), 120_000)
        e.helloAck = NxHelloAck.with {
            $0.accepted = true
            $0.version = NxProtocolVersion.with { $0.major = 1; $0.minor = min(hello.version.minor, 0) }
            $0.deviceID = identity.deviceID
            $0.deviceName = local.name
            $0.deviceKind = .mac
            $0.appVersion = local.appVersion
            $0.capabilities = common
            $0.heartbeatIntervalMs = interval
            $0.sessionID = Data.random(16)
        }
        return e
    }

    private func reject(_ code: NxErrorCode, _ detail: String) -> NxEnvelope {
        var e = NxEnvelope()
        e.helloAck = NxHelloAck.with {
            $0.accepted = false
            $0.version = NxProtocolVersion.with { $0.major = 1 }
            $0.deviceID = identity.deviceID
            $0.deviceName = local.name
            $0.deviceKind = .mac
            $0.error = NxError.with { $0.code = code; $0.detail = detail }
        }
        return e
    }
}

/// Bu Mac'in yerel ağ IPv4 adresleri (QR'a yazılır).
public enum LocalAddresses {
    public static func ipv4() -> [String] {
        var result: [String] = []
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return [] }
        defer { freeifaddrs(ifaddr) }
        for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let flags = Int32(ptr.pointee.ifa_flags)
            guard let addr = ptr.pointee.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET),
                  flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0 else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                let ip = String(cString: host)
                if !ip.hasPrefix("169.254.") { result.append(ip) }
            }
        }
        return result
    }
}
