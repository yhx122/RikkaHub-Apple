package me.rerere.rikkahub.ui.components.chat

import androidx.compose.runtime.Composable

/** Opens the native share sheet for a nonblank message body. */
fun interface MessageShareLauncher {
    fun share(text: String, attachmentUris: List<String>): Boolean
}

@Composable
expect fun rememberPlatformMessageShareLauncher(): MessageShareLauncher
