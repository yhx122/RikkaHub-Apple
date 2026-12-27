package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable

/** Deletes a composer-owned copy only when it resolves inside the app's attachments directory. */
@Composable
expect fun rememberStagedAttachmentCleaner(): (String) -> Boolean
