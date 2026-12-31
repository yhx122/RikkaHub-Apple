package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Opens the platform share sheet for an app-owned chat image when the platform supports it. */
@Composable
expect fun ShareImageAttachmentAction(uri: String, modifier: Modifier = Modifier)
