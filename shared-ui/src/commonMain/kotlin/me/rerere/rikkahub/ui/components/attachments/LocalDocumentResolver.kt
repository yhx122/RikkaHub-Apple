package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.provider.LocalDocumentResolver

@Composable
expect fun rememberPlatformLocalDocumentResolver(): LocalDocumentResolver
