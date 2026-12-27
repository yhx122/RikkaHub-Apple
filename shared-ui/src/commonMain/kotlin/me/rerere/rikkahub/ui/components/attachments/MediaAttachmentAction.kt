package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
expect fun MediaAttachmentAction(
    uri: String,
    mimeType: String?,
    isVideo: Boolean,
    modifier: Modifier = Modifier,
)
