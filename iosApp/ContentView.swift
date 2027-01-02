import SwiftUI
import UIKit
import RikkaHubSharedUI

struct ComposeRootView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(
            credentialVault: AppleKeychainCredentialVault(),
            providerProfileStore: AppleProviderProfileStore(),
            conversationSnapshotStore: AppleConversationSnapshotStore(),
            pendingOAuthSessionStore: AppleKeychainOAuthPendingSessionStore()
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
