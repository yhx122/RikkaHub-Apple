package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.provider.LocalImageResolver

@Composable
expect fun rememberPlatformLocalImageResolver(): LocalImageResolver
