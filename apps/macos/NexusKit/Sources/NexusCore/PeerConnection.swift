import Foundation
import Network
import NexusProtocol

/// Tek bir TLS bağlantısında Envelope alıp gönderme. Tüm çağrılar sunucunun seri kuyruğunda.
final class PeerConnection {
    let connection: NWConnection
    private let queue: DispatchQueue
    private var seq: UInt64 = 0
    private(set) var peerID = Data()
    private(set) var lastReceived = Date()
    private(set) var lastSent = Date()
    private(set) var isClosed = false
    var onEnvelope: ((NxEnvelope) -> Void)?
    var onClose: ((Error?) -> Void)?

    init(_ connection: NWConnection, queue: DispatchQueue) {
        self.connection = connection
        self.queue = queue
    }

    func start(onReady: @escaping () -> Void) {
        connection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                self.peerID = NexusTLS.peerID(of: self.connection) ?? Data()
                onReady()
                self.receive()
            case .failed(let e): self.finish(e)
            case .cancelled: self.finish(nil)
            default: break
            }
        }
        connection.start(queue: queue)
    }

    @discardableResult
    func send(_ envelope: NxEnvelope) -> UInt64 {
        guard !isClosed else { return 0 }
        var e = envelope
        seq += 1
        e.seq = seq
        e.sentAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        guard let data = try? e.serializedData(), !data.isEmpty, data.count <= FrameCodec.maxControl else { return 0 }
        let message = NWProtocolFramer.Message(definition: NexusFramer.definition)
        let context = NWConnection.ContentContext(identifier: "nexus", metadata: [message])
        connection.send(content: data, contentContext: context, isComplete: true, completion: .contentProcessed { [weak self] error in
            if let error { self?.finish(error) }
        })
        lastSent = Date()
        return seq
    }

    private func receive() {
        connection.receiveMessage { [weak self] content, _, _, error in
            guard let self else { return }
            if let error { self.finish(error); return }
            guard let content, let env = try? NxEnvelope(serializedBytes: content) else {
                if content == nil { self.finish(nil) } else { self.close() }
                return
            }
            self.lastReceived = Date()
            self.onEnvelope?(env)
            if !self.isClosed { self.receive() }
        }
    }

    func close() {
        guard !isClosed else { return }
        connection.cancel()
        finish(nil)
    }

    private func finish(_ error: Error?) {
        guard !isClosed else { return }
        isClosed = true
        connection.cancel()
        onClose?(error)
        onClose = nil
        onEnvelope = nil
    }
}
