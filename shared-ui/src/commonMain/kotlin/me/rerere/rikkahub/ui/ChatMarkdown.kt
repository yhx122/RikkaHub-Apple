package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.compose.components.markdownComponents
import me.rerere.rikkahub.ui.components.richtext.isSafeMarkdownUri
import me.rerere.rikkahub.ui.components.richtext.chatCodeTextStyle

/** Shared Compose Multiplatform Markdown renderer for assistant replies. */
@Composable
internal fun ChatMarkdown(content: String) {
    val platformUriHandler = LocalUriHandler.current
    val codeStyle = chatCodeTextStyle(LocalTextStyle.current)
    val safeUriHandler = remember(platformUriHandler) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (isSafeMarkdownUri(uri)) {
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
                codeBlock = { model ->
                    MarkdownHighlightedCodeBlock(
                        content = model.content,
                        node = model.node,
                        style = codeStyle,
                        showHeader = true,
                    )
                },
                codeFence = { model ->
                    MarkdownHighlightedCodeFence(
                        content = model.content,
                        node = model.node,
                        style = codeStyle,
                        showHeader = true,
                    )
                },
            ),
        )
    }
}
