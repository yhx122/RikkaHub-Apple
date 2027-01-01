package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogStore

@Composable
expect fun rememberPlatformPromptInjectionCatalogStore(): PromptInjectionCatalogStore
