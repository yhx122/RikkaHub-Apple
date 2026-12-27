import SwiftUI
import UIKit
import RikkaHubSharedUI

struct ComposeRootView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(credentialVault: AppleKeychainCredentialVault())
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
