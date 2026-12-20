import CoreImage.CIFilterBuiltins
import NexusCore
import SwiftUI

struct MenuView: View {
    @ObservedObject var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Nexus").font(.headline)
                Spacer()
                Text(model.status).font(.caption).foregroundStyle(.secondary)
            }

            if let sas = model.sas {
                SasView(prompt: sas) { model.answerSas($0) }
            } else if let qr = model.qr {
                QrView(info: qr) { model.cancelPairing() }
            } else {
                devices
                Button {
                    model.startPairing()
                } label: {
                    Label("Yeni cihaz eşle", systemImage: "qrcode")
                }
            }

            if let msg = model.lastMessage {
                Text(msg).font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }

            Divider()
            Toggle("Oturum açılışında başlat", isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) }))
                .toggleStyle(.checkbox)
            Button("Nexus'tan çık") { model.quit() }
        }
        .padding(14)
        .frame(width: 300)
    }

    @ViewBuilder private var devices: some View {
        if model.paired.isEmpty {
            Text("Henüz eşleşmiş cihaz yok. Telefonundaki Nexus'u açıp QR kodu okut.")
                .font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
        } else {
            ForEach(model.paired) { peer in
                let live = model.connected.first { $0.id == peer.id }
                HStack(spacing: 10) {
                    Image(systemName: peer.kind == 3 ? "ipad" : "iphone")
                        .font(.title3)
                        .foregroundStyle(live == nil ? .secondary : Color.accentColor)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(peer.name).font(.body)
                        Text(live.map { c in c.rttMs.map { "Bağlı · \($0) ms" } ?? "Bağlı" } ?? "Bağlı değil")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer()
                    Menu {
                        Button("Eşleşmeyi kaldır", role: .destructive) { model.unpair(peer) }
                    } label: { Image(systemName: "ellipsis") }
                        .menuStyle(.borderlessButton)
                        .fixedSize()
                }
            }
        }
    }
}

struct QrView: View {
    let info: QrPairingInfo
    let cancel: () -> Void

    var body: some View {
        VStack(spacing: 10) {
            Text("Telefonundaki Nexus ile bu kodu okut").font(.callout)
            if let image = Self.render(info.uri) {
                Image(nsImage: image).interpolation(.none).resizable().frame(width: 200, height: 200)
            }
            Text("Kod 2 dakika geçerli. Telefon listede bu Mac'i görürse 6 haneli kodla da eşleşebilirsin.")
                .font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button("Vazgeç", action: cancel)
        }
        .frame(maxWidth: .infinity)
    }

    static func render(_ text: String) -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 8, y: 8)) else { return nil }
        let rep = NSCIImageRep(ciImage: output)
        let image = NSImage(size: rep.size)
        image.addRepresentation(rep)
        return image
    }
}

struct SasView: View {
    let prompt: AppModel.SasPrompt
    let answer: (Bool) -> Void

    var body: some View {
        VStack(spacing: 10) {
            Text("\(prompt.peerName) eşleşmek istiyor").font(.callout)
            Text(PairingCrypto.display(prompt.code))
                .font(.system(size: 34, weight: .semibold, design: .monospaced))
            Text("Telefonda da aynı kod görünüyor mu?").font(.caption).foregroundStyle(.secondary)
            HStack {
                Button("Farklı") { answer(false) }
                Button("Aynı") { answer(true) }.keyboardShortcut(.defaultAction)
            }
        }
        .frame(maxWidth: .infinity)
    }
}
