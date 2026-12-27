package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownTable
import com.mikepenz.markdown.compose.elements.MarkdownTableHeader
import com.mikepenz.markdown.compose.elements.MarkdownTableRow
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.compose.components.markdownComponents
import me.rerere.rikkahub.ui.components.richtext.isSafeMarkdownUri
import me.rerere.rikkahub.ui.components.richtext.chatCodeTextStyle
import me.rerere.rikkahub.ui.components.richtext.MARKDOWN_TABLE_SCROLL_DESCRIPTION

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
                table = { model ->
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val tableWidth = maxWidth * markdownTableWidthMultiplier(model.content)
                        Box(
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                                .semantics { contentDescription = MARKDOWN_TABLE_SCROLL_DESCRIPTION },
                        ) {
                            Box(Modifier.width(tableWidth)) {
                                MarkdownTable(
                                    content = model.content,
                                    node = model.node,
                                    style = model.typography.text,
                                    headerBlock = { content, header, width, style ->
                                        MarkdownTableHeader(
                                            content = content,
                                            header = header,
                                            tableWidth = width,
                                            style = style,
                                            maxLines = Int.MAX_VALUE,
                                            overflow = TextOverflow.Clip,
                                        )
                                    },
                                    rowBlock = { content, header, width, style ->
                                        MarkdownTableRow(
                                            content = content,
                                            header = header,
                                            tableWidth = width,
                                            style = style,
                                            maxLines = Int.MAX_VALUE,
                                            overflow = TextOverflow.Clip,
                                        )
                                    },
                                )
                            }
                        }
                    }
                },
            ),
        )
    }
}

