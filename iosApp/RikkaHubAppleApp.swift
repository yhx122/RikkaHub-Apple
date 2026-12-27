import SwiftUI

@main
struct RikkaHubAppleApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeRootView()
                .ignoresSafeArea(.keyboard)
                .onOpenURL { url in
                    Task {
                        _ = await AppleOAuthCallbackRegistry.shared.deliver(callbackUrl: url.absoluteString)
                    }
                }
        }
    }
}
