package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Opens the user-selected app-private document through the platform's native viewer/share UI. */
@Composable
expect fun DocumentAttachmentAction(uri: String, fileName: String, modifier: Modifier = Modifier)
