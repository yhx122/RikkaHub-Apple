package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownText
import com.mikepenz.markdown.compose.elements.MarkdownTable
import com.mikepenz.markdown.compose.elements.MarkdownTableHeader
import com.mikepenz.markdown.compose.elements.MarkdownTableRow
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownInlineContent
import me.rerere.rikkahub.ui.components.richtext.isSafeMarkdownUri
import me.rerere.rikkahub.ui.components.richtext.chatCodeTextStyle
import me.rerere.rikkahub.ui.components.richtext.MARKDOWN_TABLE_SCROLL_DESCRIPTION
import me.rerere.rikkahub.ui.components.richtext.GfmMathSpan
import me.rerere.rikkahub.ui.components.richtext.codeBlockCopyLabel
import me.rerere.rikkahub.ui.components.richtext.codeBlockClipboardText
import me.rerere.rikkahub.ui.components.richtext.gfmMathSpans
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import ru.wertik.orcex.core.LatexParser
import ru.wertik.orcex.layout.MathLayoutEngine
import ru.wertik.orcex.layout.MathStyle
import ru.wertik.orcex.render.compose.OrcexMath
import ru.wertik.orcex.render.compose.rememberComposeMathRenderer

/** Shared Compose Multiplatform Markdown renderer for assistant replies. */
@Composable
internal fun ChatMarkdown(content: String, enableLatexRendering: Boolean = true) {
    val platformUriHandler = LocalUriHandler.current
    val codeStyle = chatCodeTextStyle(LocalTextStyle.current)
    val allMathSpans = remember(content) { gfmMathSpans(content) }
    val mathSpans = if (enableLatexRendering) allMathSpans else emptyList()
    val density = LocalDensity.current
    val textFontSize = LocalTextStyle.current.fontSize
    val mathFontSize = with(density) { textFontSize.takeOrElse { 16.sp }.toPx() }
    val mathRenderer = rememberComposeMathRenderer(FontFamily.Serif)
    val mathEngine = remember(mathRenderer) { MathLayoutEngine(mathRenderer) }
    val mathLayouts = remember(mathSpans, mathFontSize, mathEngine) {
        mathSpans.mapNotNull { span ->
            runCatching {
                val multiplier = if (span.isBlock) 1.2f else 1f
                mathEngine.layout(LatexParser().parse(span.formula), MathStyle(fontSize = mathFontSize * multiplier))
            }.getOrNull()?.let { span to it }
        }.toMap()
    }
    val inlineMathByRange = remember(allMathSpans) {
        allMathSpans.filterNot(GfmMathSpan::isBlock).associateBy { it.startOffset to it.endOffset }
    }
    val mathColor = MaterialTheme.colorScheme.onSurface
    val inlineContent = markdownInlineContent(
        mathSpans.filterNot(GfmMathSpan::isBlock).mapNotNull { span ->
            val layout = mathLayouts[span] ?: return@mapNotNull null
            val placeholder = with(density) {
                Placeholder(
                    width = layout.width.coerceAtLeast(1f).toDp().toSp(),
                    height = layout.height.coerceAtLeast(1f).toDp().toSp(),
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                )
            }
            span.inlineContentId to InlineTextContent(placeholder) {
                OrcexMath(layout, mathRenderer, color = mathColor, contentDescription = span.formula)
            }
        }.toMap(),
    )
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
            inlineContent = inlineContent,
            annotator = markdownAnnotator(annotate = { source, child ->
                if (child.type == GFMElementTypes.INLINE_MATH) {
                    val span = inlineMathByRange[child.startOffset to child.endOffset]
                    if (span != null) {
                        if (enableLatexRendering && mathLayouts[span] != null) appendInlineContent(span.inlineContentId, span.formula)
                        else append(source.substring(child.startOffset, child.endOffset))
                        true
                    } else false
                } else false
            }),
            components = markdownComponents(
                codeBlock = { model ->
                    CopyableMarkdownCode(content = model.content) {
                        MarkdownHighlightedCodeBlock(
                            content = model.content,
                            node = model.node,
                            style = codeStyle,
                            showHeader = true,
                        )
                    }
                },
                codeFence = { model ->
                    CopyableMarkdownCode(content = model.content) {
                        MarkdownHighlightedCodeFence(
                            content = model.content,
                            node = model.node,
                            style = codeStyle,
                            showHeader = true,
                        )
                    }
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
                custom = { type, model ->
                    val blockMath = if (type == GFMElementTypes.BLOCK_MATH) {
                        allMathSpans.firstOrNull { it.isBlock && it.startOffset == model.node.startOffset }
                    } else null
                    if (blockMath != null) {
                        val layout = mathLayouts[blockMath]
                        if (enableLatexRendering && layout != null) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                OrcexMath(layout, mathRenderer, color = mathColor, contentDescription = blockMath.formula)
                            }
                        } else {
                            Text(content.substring(model.node.startOffset, model.node.endOffset))
                        }
                    } else {
                        MarkdownText(model.content, model.node, style = model.typography.text)
                    }
                },
            ),
        )
    }
}

@Composable
private fun CopyableMarkdownCode(content: String, renderedCode: @Composable () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(content) { mutableStateOf(false) }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
        ) {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(codeBlockClipboardText(content)))
                    copied = true
                },
                modifier = Modifier.semantics {
                    contentDescription = codeBlockCopyLabel(copied)
                    if (copied) stateDescription = "代码已复制到剪贴板"
                },
            ) { Text(codeBlockCopyLabel(copied)) }
        }
        renderedCode()
    }
}
