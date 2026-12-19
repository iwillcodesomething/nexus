import Foundation
import NexusProtocol

/// Kalıcı kontrol kanalı: heartbeat ve kapanış (PROTOCOL §5.2).
public final class ControlSession {
    public let peer: PeerRecord
    public let heartbeatInterval: TimeInterval
    public private(set) var rttMs: Int?
    let connection: PeerConnection
    private let queue: DispatchQueue
    private var timer: DispatchSourceTimer?
    private var pending: [UInt64: Date] = [:]
    var onChange: (() -> Void)?
    var onClosed: ((String) -> Void)?
    var onEnvelope: ((NxEnvelope) -> Void)?

    init(connection: PeerConnection, peer: PeerRecord, heartbeatInterval: TimeInterval, queue: DispatchQueue) {
        self.connection = connection
        self.peer = peer
        self.heartbeatInterval = heartbeatInterval
        self.queue = queue
    }

    var deadAfter: TimeInterval { 2 * heartbeatInterval + 5 }

    func start() {
        connection.onEnvelope = { [weak self] env in self?.handle(env) }
        connection.onClose = { [weak self] _ in self?.stopped("bağlantı kapandı") }
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + 1, repeating: 1)
        t.setEventHandler { [weak self] in self?.tick() }
        t.resume()
        timer = t
    }

    public func ping() {
        let nonce = UInt64.random(in: 1...UInt64.max)
        pending[nonce] = Date()
        var e = NxEnvelope()
        e.ping = NxPing.with { $0.nonce = nonce }
        connection.send(e)
    }

    func send(_ e: NxEnvelope) { connection.send(e) }

    private func tick() {
        let now = Date()
        if now.timeIntervalSince(connection.lastReceived) > deadAfter { close(reason: .unspecified, why: "heartbeat zaman aşımı"); return }
        if now.timeIntervalSince(connection.lastSent) >= heartbeatInterval { ping() }
        pending = pending.filter { now.timeIntervalSince($0.value) < deadAfter }
    }

    private func handle(_ env: NxEnvelope) {
        switch env.body {
        case .ping(let p):
            var r = NxEnvelope()
            r.replyTo = env.seq
            r.pong = NxPong.with { $0.nonce = p.nonce }
            connection.send(r)
        case .pong(let p):
            if let sent = pending.removeValue(forKey: p.nonce) {
                rttMs = Int(Date().timeIntervalSince(sent) * 1000)
                onChange?()
            }
        case .goodbye(let g):
            stopped(g.reason == .sleep ? "karşı taraf uyudu" : "karşı taraf kapattı")
        default:
            onEnvelope?(env)
        }
    }

    /// Düzgün kapanış: Goodbye gönder, bağlantıyı kapat.
    public func close(reason: NxGoodbyeReason, why: String = "yerel kapanış") {
        if reason != .unspecified {
            var e = NxEnvelope()
            e.goodbye = NxGoodbye.with { $0.reason = reason }
            connection.send(e)
        }
        // Goodbye'ın gitmesi için kısa bir süre tanı.
        queue.asyncAfter(deadline: .now() + 0.2) { [weak self] in self?.connection.close() }
        stopped(why)
    }

    private func stopped(_ why: String) {
        timer?.cancel()
        timer = nil
        let cb = onClosed
        onClosed = nil
        cb?(why)
    }
}
