package me.rerere.rikkahub.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.isSpecified
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCode
import com.mikepenz.markdown.compose.elements.MarkdownText
import com.mikepenz.markdown.compose.elements.MarkdownTable
import com.mikepenz.markdown.compose.elements.MarkdownTableHeader
import com.mikepenz.markdown.compose.elements.MarkdownTableRow
import com.mikepenz.markdown.compose.elements.LocalTableRowIndex
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownInlineContent
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.SyntaxThemes
import coil3.compose.AsyncImage
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import me.rerere.rikkahub.ui.components.richtext.isSafeMarkdownUri
import me.rerere.rikkahub.ui.components.richtext.markdownUriOpenFailureMessage
import me.rerere.rikkahub.ui.components.richtext.MarkdownDetailsBlock
import me.rerere.rikkahub.ui.components.richtext.markdownDetailsDocument
import me.rerere.rikkahub.ui.components.richtext.chatCodeTextStyle
import me.rerere.rikkahub.ui.components.richtext.chatCodeUsesDarkPalette
import me.rerere.rikkahub.ui.components.richtext.markdownInlineCodeStyle
import me.rerere.rikkahub.ui.components.richtext.MARKDOWN_TABLE_SCROLL_DESCRIPTION
import me.rerere.rikkahub.ui.components.richtext.markdownTableWidthMultiplier
import me.rerere.rikkahub.ui.components.richtext.markdownTableSource
import me.rerere.rikkahub.ui.components.richtext.markdownTableCopyLabel
import me.rerere.rikkahub.ui.components.richtext.markdownTableHeaderAccessibilityLabel
import me.rerere.rikkahub.ui.components.richtext.markdownTableRowAccessibilityLabel
import me.rerere.rikkahub.ui.components.richtext.markdownTaskCheckboxState
import me.rerere.rikkahub.ui.components.richtext.taskCheckboxStateDescription
import me.rerere.rikkahub.ui.components.richtext.GfmMathSpan
import me.rerere.rikkahub.ui.components.richtext.codeBlockCopyLabel
import me.rerere.rikkahub.ui.components.richtext.codeBlockClipboardText
import me.rerere.rikkahub.ui.components.richtext.codeBlockCopyAccessibilityDescription
import me.rerere.rikkahub.ui.components.richtext.codeBlockCanCollapse
import me.rerere.rikkahub.ui.components.richtext.codeBlockExpandLabel
import me.rerere.rikkahub.ui.components.richtext.codeBlockExpandStateDescription
import me.rerere.rikkahub.ui.components.richtext.codeBlockPreviewContent
import me.rerere.rikkahub.ui.components.richtext.codeBlockRemainingLineCount
import me.rerere.rikkahub.ui.components.richtext.gfmMathSpans
import me.rerere.rikkahub.ui.components.richtext.layoutGfmMathSpan
import me.rerere.rikkahub.ui.components.richtext.gfmCitationSpans
import me.rerere.rikkahub.ui.components.richtext.markdownCodeBlockLanguage
import me.rerere.rikkahub.ui.components.richtext.syntaxHighlightLanguage
import me.rerere.rikkahub.ui.components.richtext.renderableStreamingMarkdown
import me.rerere.rikkahub.ui.components.richtext.gfmInlineColorSpans
import me.rerere.rikkahub.ui.components.richtext.gfmTextColorSpans
import me.rerere.rikkahub.ui.components.richtext.markdownImageSource
import me.rerere.rikkahub.ui.components.richtext.isSafeMarkdownImageUri
import me.rerere.rikkahub.ui.components.richtext.markdownImageFallbackText
import me.rerere.rikkahub.ui.components.richtext.markdownImageLoadFailureText
import me.rerere.rikkahub.ui.components.richtext.CitationDecoration
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import ru.wertik.orcex.layout.MathLayoutEngine
import ru.wertik.orcex.render.compose.OrcexMath
import ru.wertik.orcex.render.compose.rememberComposeMathRenderer

/** Shared Compose Multiplatform Markdown renderer for assistant replies. */
@Composable
internal fun ChatMarkdown(content: String, enableLatexRendering: Boolean = true) {
    val markdownContent = remember(content) { renderableStreamingMarkdown(content) }
    val detailsDocument = remember(markdownContent) { markdownDetailsDocument(markdownContent) }
    val detailsByStart = remember(detailsDocument) { detailsDocument.blocks.associateBy(MarkdownDetailsBlock::startOffset) }
    val platformUriHandler = LocalUriHandler.current
    var linkOpenFeedback by remember(content) { mutableStateOf<String?>(null) }
    val safeUriHandler = remember(platformUriHandler, content) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val allowed = isSafeMarkdownUri(uri)
                val failed = if (allowed) runCatching { platformUriHandler.openUri(uri) }.isFailure else false
                linkOpenFeedback = markdownUriOpenFailureMessage(allowed, failed)
            }
        }
    }
    val codeStyle = chatCodeTextStyle(LocalTextStyle.current)
    val darkCodePalette = chatCodeUsesDarkPalette(MaterialTheme.colorScheme.surface)
    val codeHighlightsBuilder = remember(darkCodePalette) {
        Highlights.Builder().theme(SyntaxThemes.atom(darkMode = darkCodePalette))
    }
    // Parse the same streaming-normalized source that CMP receives. This includes the synthetic
    // closing delimiter for an in-progress display-math block, while code fences stay untouched.
    val allMathSpans = remember(markdownContent) { gfmMathSpans(markdownContent) }
    val citationSpans = remember(content) { gfmCitationSpans(content) }
    val colorCodeSpans = remember(content) { gfmInlineColorSpans(content) }
    val textColorSpans = remember(content) { gfmTextColorSpans(content) }
    val colorCodesByRange = remember(colorCodeSpans) {
        colorCodeSpans.associateBy { it.startOffset to it.endOffset }
    }
    val citationsByRange = remember(citationSpans) {
        citationSpans.associateBy { it.startOffset to it.endOffset }
    }
    val mathSpans = if (enableLatexRendering) allMathSpans else emptyList()
    val density = LocalDensity.current
    val textFontSize = LocalTextStyle.current.fontSize
    val mathFontSize = with(density) { (if (textFontSize.isSpecified) textFontSize else 16.sp).toPx() }
    val mathRenderer = rememberComposeMathRenderer(FontFamily.Serif)
    val mathEngine = remember(mathRenderer) { MathLayoutEngine(mathRenderer) }
    val mathLayouts = remember(mathSpans, mathFontSize, mathEngine) {
        mathSpans.mapNotNull { span -> layoutGfmMathSpan(span, mathEngine, mathFontSize)?.let { span to it } }.toMap()
    }
    val inlineMathByRange = remember(allMathSpans) {
        allMathSpans.filterNot(GfmMathSpan::isBlock).associateBy { it.startOffset to it.endOffset }
    }
    val mathColor = MaterialTheme.colorScheme.onSurface
    val mathInlineContent = mathSpans.filterNot(GfmMathSpan::isBlock).mapNotNull { span ->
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
        }.toMap()
    val citationInlineContent = citationSpans.mapNotNull { span ->
        val domain: String
        val url: String?
        when (val decoration = span.decoration) {
            is CitationDecoration.Render -> {
                domain = decoration.domain
                url = null
            }
            is CitationDecoration.RenderUrl -> {
                domain = decoration.domain
                url = decoration.url
            }
            CitationDecoration.NotCitation,
            CitationDecoration.SuppressInvalidCitation -> return@mapNotNull null
        }
        val visibleLabel = domain.ifBlank { "来源" }
        val placeholderWidth = (visibleLabel.length.coerceIn(1, 24) * 6 + 14).sp
        span.inlineContentId to InlineTextContent(
            Placeholder(placeholderWidth, 18.sp, PlaceholderVerticalAlign.TextCenter),
        ) {
            Text(
                text = visibleLabel,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape)
                    .then(
                        url?.let { target ->
                            Modifier.clickable(onClickLabel = "打开来源") {
                                safeUriHandler.openUri(target)
                            }
                        } ?: Modifier,
                    )
                    .semantics {
                        contentDescription = if (url != null) "打开来源 $visibleLabel" else "来源 $visibleLabel"
                    },
                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onTertiaryContainer),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }.toMap()
    val swatchSizeSp = ((if (textFontSize.isSpecified) textFontSize else 16.sp).value * 0.85f).sp
    val swatchSizeDp = with(density) { swatchSizeSp.toDp() }
    val swatchMarginDp = swatchSizeDp * 0.15f
    val swatchesById = colorCodeSpans.associate { it.inlineContentId to it.color } +
        textColorSpans.associate { it.inlineContentId to it.color }
    val colorCodeInlineContent = swatchesById.mapValues { (inlineContentId, colorCode) ->
        val color = Color(
            red = colorCode.red / 255f,
            green = colorCode.green / 255f,
            blue = colorCode.blue / 255f,
            alpha = colorCode.alpha / 255f,
        )
        val placeholderWidth = with(density) { (swatchSizeDp + swatchMarginDp * 2).toSp() }
        InlineTextContent(
            Placeholder(placeholderWidth, swatchSizeSp, PlaceholderVerticalAlign.TextCenter),
        ) {
            Box(
                Modifier
                    .padding(horizontal = swatchMarginDp)
                    .size(swatchSizeDp)
                    .background(color, RoundedCornerShape(3.dp))
                    .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
                    .semantics { contentDescription = colorCode.accessibleLabel },
            )
        }
    }
    val inlineContent = markdownInlineContent(mathInlineContent + citationInlineContent + colorCodeInlineContent)
    CompositionLocalProvider(LocalUriHandler provides safeUriHandler) {
        Column(Modifier.fillMaxWidth()) {
            Markdown(
                content = detailsDocument.markdown,
                modifier = Modifier.fillMaxWidth(),
                colors = markdownColor(inlineCodeBackground = Color.Transparent),
                typography = markdownTypography(
                    inlineCode = markdownInlineCodeStyle(LocalTextStyle.current, MaterialTheme.colorScheme.primary),
                ),
                inlineContent = inlineContent,
                annotator = markdownAnnotator(annotate = { source, child ->
                if (child.type == GFMElementTypes.INLINE_MATH) {
                    val span = inlineMathByRange[child.startOffset to child.endOffset]
                    if (span != null) {
                        if (enableLatexRendering && mathLayouts[span] != null) appendInlineContent(span.inlineContentId, span.formula)
                        else append(source.substring(child.startOffset, child.endOffset))
                        true
                    } else false
                } else if (child.type == MarkdownElementTypes.CODE_SPAN) {
                    val color = colorCodesByRange[child.startOffset to child.endOffset]
                    if (color != null) {
                        appendInlineContent(color.inlineContentId, color.color.accessibleLabel)
                    }
                    false
                } else if (child.type == MarkdownTokenTypes.TEXT) {
                    val spans = textColorSpans.filter {
                        it.startOffset >= child.startOffset && it.endOffset <= child.endOffset
                    }
                    if (spans.isEmpty()) {
                        false
                    } else {
                        var cursor = child.startOffset
                        spans.forEach { span ->
                            append(source.substring(cursor, span.startOffset))
                            appendInlineContent(span.inlineContentId, span.color.accessibleLabel)
                            append(source.substring(span.startOffset, span.endOffset))
                            cursor = span.endOffset
                        }
                        append(source.substring(cursor, child.endOffset))
                        true
                    }
                } else {
                    val citation = citationsByRange[child.startOffset to child.endOffset] ?: return@markdownAnnotator false
                    when (val decoration = citation.decoration) {
                        CitationDecoration.NotCitation -> false
                        CitationDecoration.SuppressInvalidCitation -> true
                        is CitationDecoration.Render -> {
                            appendInlineContent(citation.inlineContentId, "来源 ${decoration.domain}")
                            true
                        }
                        is CitationDecoration.RenderUrl -> {
                            appendInlineContent(citation.inlineContentId, "来源 ${decoration.domain}")
                            true
                        }
                    }
                }
                }),
                components = markdownComponents(
                codeBlock = { model ->
                    val language = markdownCodeBlockLanguage(model.content, model.node)
                    val highlightLanguage = syntaxHighlightLanguage(language)
                    CopyableMarkdownCode(content = model.content, language = language) { visibleCode ->
                        MarkdownHighlightedCode(
                            code = visibleCode,
                            language = highlightLanguage,
                            style = codeStyle,
                            highlightsBuilder = codeHighlightsBuilder,
                            showHeader = true,
                        )
                    }
                },
                codeFence = { model ->
                    val language = markdownCodeBlockLanguage(model.content, model.node)
                    val highlightLanguage = syntaxHighlightLanguage(language)
                    CopyableMarkdownCode(content = model.content, language = language) { visibleCode ->
                        MarkdownHighlightedCode(
                            code = visibleCode,
                            language = highlightLanguage,
                            style = codeStyle,
                            highlightsBuilder = codeHighlightsBuilder,
                            showHeader = true,
                        )
                    }
                },
                checkbox = { model ->
                    val checked = markdownTaskCheckboxState(model.content, model.node) ?: false
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                        enabled = false,
                        modifier = Modifier.semantics {
                            stateDescription = taskCheckboxStateDescription(checked)
                        },
                    )
                },
                image = { model -> ChatMarkdownImage(model.content, model.node) },
                inlineImage = { model -> ChatMarkdownImage(model.content, model.node) },
                table = { model ->
                    val clipboard = LocalClipboardManager.current
                    val tableSource = remember(model.content, model.node) { markdownTableSource(model.content, model.node) }
                    var tableCopied by remember(tableSource) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                enabled = tableSource != null,
                                onClick = {
                                    tableSource?.let { source ->
                                        clipboard.setText(AnnotatedString(source))
                                        tableCopied = true
                                    }
                                },
                                modifier = Modifier.semantics {
                                    contentDescription = markdownTableCopyLabel(tableCopied)
                                    if (tableCopied) stateDescription = "Markdown 表格已复制到剪贴板"
                                },
                            ) { Text(markdownTableCopyLabel(tableCopied)) }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val layoutContent = tableSource ?: model.content
                            val tableWidth = maxWidth * markdownTableWidthMultiplier(layoutContent, maxWidth.value)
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
                                            Box(
                                                Modifier.semantics {
                                                    contentDescription = markdownTableHeaderAccessibilityLabel(tableSource)
                                                        ?: "Markdown 表格表头"
                                                },
                                            ) {
                                                MarkdownTableHeader(
                                                    content = content,
                                                    header = header,
                                                    tableWidth = width,
                                                    style = style,
                                                    maxLines = Int.MAX_VALUE,
                                                    overflow = TextOverflow.Clip,
                                                )
                                            }
                                        },
                                        rowBlock = { content, header, width, style ->
                                            val rowIndex = LocalTableRowIndex.current
                                            Box(
                                                Modifier.semantics {
                                                    markdownTableRowAccessibilityLabel(tableSource, rowIndex)?.let {
                                                        contentDescription = it
                                                    }
                                                },
                                            ) {
                                                MarkdownTableRow(
                                                    content = content,
                                                    header = header,
                                                    tableWidth = width,
                                                    style = style,
                                                    maxLines = Int.MAX_VALUE,
                                                    overflow = TextOverflow.Clip,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
                custom = { type, model ->
                    val details = if (type == MarkdownElementTypes.HTML_BLOCK) {
                        detailsByStart[model.node.startOffset]
                    } else null
                    val blockMath = if (type == GFMElementTypes.BLOCK_MATH) {
                        allMathSpans.firstOrNull { it.isBlock && it.startOffset == model.node.startOffset }
                    } else null
                    if (details != null) {
                        MarkdownDetailsDisclosure(details, enableLatexRendering)
                    } else if (blockMath != null) {
                        val layout = mathLayouts[blockMath]
                        if (enableLatexRendering && layout != null) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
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
            linkOpenFeedback?.let { feedback ->
                Text(
                    feedback,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics {
                        contentDescription = feedback
                        liveRegion = LiveRegionMode.Polite
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun MarkdownDetailsDisclosure(details: MarkdownDetailsBlock, enableLatexRendering: Boolean) {
    var expanded by rememberSaveable(details.initiallyOpen) { mutableStateOf(details.initiallyOpen) }
    Column(Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.semantics {
                contentDescription = details.summary
                stateDescription = if (expanded) "详情已展开" else "详情已折叠"
            },
        ) {
            Text(details.summary, style = MaterialTheme.typography.titleSmall)
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 22.dp, top = 4.dp)) {
                ChatMarkdown(details.body, enableLatexRendering)
            }
        }
    }
}

@Composable
private fun CopyableMarkdownCode(content: String, language: String?, renderedCode: @Composable (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(content) { mutableStateOf(false) }
    var expanded by remember(content) { mutableStateOf(false) }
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
                    contentDescription = codeBlockCopyAccessibilityDescription(language, copied)
                    if (copied) stateDescription = "代码已复制到剪贴板"
                },
            ) { Text(codeBlockCopyLabel(copied)) }
        }
        renderedCode(codeBlockPreviewContent(content, expanded))
        if (codeBlockCanCollapse(content)) {
            val expandLabel = codeBlockExpandLabel(expanded, codeBlockRemainingLineCount(content))
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.semantics {
                    contentDescription = expandLabel
                    stateDescription = codeBlockExpandStateDescription(content, expanded)
                },
            ) { Text(expandLabel) }
        }
    }
}

@Composable
private fun ChatMarkdownImage(content: String, node: org.intellij.markdown.ast.ASTNode) {
    val source = markdownImageSource(content, node)
    if (source == null || !isSafeMarkdownImageUri(source.url)) {
        Text(
            markdownImageFallbackText(source?.altText.orEmpty()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    var loadFailed by remember(source.url) { mutableStateOf(false) }
    if (loadFailed) {
        Text(
            markdownImageLoadFailureText(source.altText),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    AsyncImage(
        model = source.url,
        contentDescription = source.altText.takeIf(String::isNotBlank) ?: "Markdown 图片",
        contentScale = ContentScale.Fit,
        onError = { loadFailed = true },
        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).clip(RoundedCornerShape(12.dp)),
    )
}
