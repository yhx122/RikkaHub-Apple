package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.LocalCredentialVault
import me.rerere.rikkahub.ui.theme.RikkaHubAppleTheme
import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Initial native host screen that exercises the migrated original CardGroup. */
@Composable
fun RikkaHubAppleRoot(credentialVault: CredentialVault) {
    var darkThemeOverride by remember { mutableStateOf<Boolean?>(null) }
    val darkTheme = darkThemeOverride ?: isSystemInDarkTheme()

    RikkaHubAppleTheme(darkTheme = darkTheme) {
        androidx.compose.runtime.CompositionLocalProvider(LocalCredentialVault provides credentialVault) {
            Scaffold(containerColor = MaterialTheme.colorScheme.background) { contentPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Text("RikkaHub", style = MaterialTheme.typography.headlineMedium)
                    CardGroup(title = { Text("外观") }) {
                        switchItem(
                            checked = darkTheme,
                            onCheckedChange = { darkThemeOverride = it },
                            headlineContent = { Text("深色主题") },
                            supportingContent = { Text("使用 RikkaHub 原版 Sakura 配色与 Expressive 动效") },
                        )
                    }
                    CardGroup(title = { Text("版本") }) {
                        item(
                            headlineContent = { Text("RikkaHub 3.4.1") },
                            supportingContent = { Text("iOS/iPadOS CMP 构建链路已连接") },
                        )
                    }
                }
            }
        }
    }
}
