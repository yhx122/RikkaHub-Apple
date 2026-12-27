import SwiftUI

@main
struct RikkaHubAppleApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var leftActiveScene = false
    @State private var receivedOAuthCallback = false

    var body: some Scene {
        WindowGroup {
            ComposeRootView()
                .ignoresSafeArea(.keyboard)
                .onOpenURL { url in
                    receivedOAuthCallback = true
                    Task {
                        _ = await AppleOAuthCallbackRegistry.shared.deliver(callbackUrl: url.absoluteString)
                    }
                }
                .onChange(of: scenePhase) { phase in
                    if phase != .active {
                        leftActiveScene = true
                    } else if leftActiveScene {
                        leftActiveScene = false
                        let callbackArrived = receivedOAuthCallback
                        receivedOAuthCallback = false
                        if !callbackArrived {
                            _ = AppleOAuthCallbackRegistry.shared.cancelPending()
                        }
                    }
                }
        }
    }
}
