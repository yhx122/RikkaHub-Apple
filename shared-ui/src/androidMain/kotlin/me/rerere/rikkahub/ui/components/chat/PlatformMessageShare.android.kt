package me.rerere.rikkahub.ui.components.chat

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPlatformMessageShareLauncher(): MessageShareLauncher {
    val context = LocalContext.current
    return remember(context) {
        MessageShareLauncher { text, _ ->
            val shareText = shareableMessageText(text) ?: return@MessageShareLauncher false
            runCatching {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(Intent.createChooser(sendIntent, null))
            }.isSuccess
        }
    }
}
