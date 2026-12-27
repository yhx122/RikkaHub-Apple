package me.rerere.rikkahub.ui

import androidx.compose.ui.window.ComposeUIViewController
import me.rerere.rikkahub.shared.core.security.CredentialVault
import platform.UIKit.UIViewController

fun MainViewController(credentialVault: CredentialVault): UIViewController = ComposeUIViewController {
    RikkaHubAppleRoot(credentialVault)
}
