import SwiftUI

@main
struct NexusApp: App {
    @StateObject private var model = AppModel()

    var body: some Scene {
        MenuBarExtra {
            MenuView(model: model)
        } label: {
            Image(systemName: model.connected.isEmpty ? "iphone.slash" : "iphone.radiowaves.left.and.right")
        }
        .menuBarExtraStyle(.window)
    }
}
