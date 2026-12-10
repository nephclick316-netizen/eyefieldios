import SwiftUI
import SharedUI

@main
struct iOSApp: App {
    init() {
        IosAgoraBridge.shared.register(engine: SwiftAgoraCallEngine())
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .onOpenURL { _ in
                    // Deep links (eyefield://...) handled on app foreground
                }
        }
    }
}
