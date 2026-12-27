package me.rerere.rikkahub.ui

import androidx.compose.ui.window.ComposeUIViewController
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.provider.ProviderProfileStore
import me.rerere.rikkahub.shared.core.chat.ConversationSnapshotStore
import platform.UIKit.UIViewController

fun MainViewController(
    credentialVault: CredentialVault,
    providerProfileStore: ProviderProfileStore,
    conversationSnapshotStore: ConversationSnapshotStore,
): UIViewController = ComposeUIViewController {
    RikkaHubAppleRoot(credentialVault, providerProfileStore, conversationSnapshotStore)
}
