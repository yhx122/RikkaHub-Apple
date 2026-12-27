package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.mikepenz.markdown.compose.elements.highlightedCodeBlock
import com.mikepenz.markdown.compose.elements.highlightedCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.compose.components.markdownComponents

/** Shared Compose Multiplatform Markdown renderer for assistant replies. */
@Composable
internal fun ChatMarkdown(content: String) {
    val platformUriHandler = LocalUriHandler.current
    val safeUriHandler = remember(platformUriHandler) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val scheme = uri.substringBefore(':', missingDelimiterValue = "").lowercase()
                if (scheme == "http" || scheme == "https" || scheme == "mailto") {
                    platformUriHandler.openUri(uri)
                }
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides safeUriHandler) {
        Markdown(
            content = content,
            modifier = Modifier.fillMaxWidth(),
            components = markdownComponents(
                codeBlock = highlightedCodeBlock,
                codeFence = highlightedCodeFence,
            ),
        )
    }
}
