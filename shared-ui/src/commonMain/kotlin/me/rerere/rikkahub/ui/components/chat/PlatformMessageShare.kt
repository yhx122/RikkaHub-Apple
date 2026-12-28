package me.rerere.rikkahub.ui.components.chat

import androidx.compose.runtime.Composable

/** Opens the native share sheet for a nonblank message body. */
fun interface MessageShareLauncher {
    fun share(text: String): Boolean
}

@Composable
expect fun rememberPlatformMessageShareLauncher(): MessageShareLauncher

internal fun shareableMessageText(text: String): String? = text.takeIf(String::isNotBlank)
