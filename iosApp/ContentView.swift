import SwiftUI
import UIKit
import RikkaHubSharedUI

struct ComposeRootView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(
            credentialVault: AppleKeychainCredentialVault(),
            providerProfileStore: AppleProviderProfileStore(),
            conversationSnapshotStore: AppleConversationSnapshotStore()
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
