package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.ast.ASTNode

internal data class MarkdownDetailsBlock(
    val startOffset: Int,
    val endOffset: Int,
    val summary: String,
    val body: String,
    val initiallyOpen: Boolean,
)

internal data class MarkdownDetailsDocument(
    val markdown: String,
    val blocks: List<MarkdownDetailsBlock>,
)

/** Reads the original GFM/BetterText HTML details block without modifying its Markdown body. */
internal fun markdownDetailsBlock(content: String, node: ASTNode): MarkdownDetailsBlock? {
    val start = node.startOffset
    if (start < 0 || node.endOffset < start || node.endOffset > content.length) return null
    if (node.type != org.intellij.markdown.MarkdownElementTypes.HTML_BLOCK) return null
    val match = DETAILS_BLOCK.find(content.substring(start)) ?: return null
    if (match.range.first != 0) return null
    val attributes = match.groupValues[1]
    val summary = match.groupValues[2].trim()
    val body = match.groupValues[3].trim('\r', '\n')
    if (summary.isEmpty()) return null
    return MarkdownDetailsBlock(
        startOffset = start,
        endOffset = start + match.range.last + 1,
        summary = summary,
        body = body,
        initiallyOpen = DETAILS_OPEN_ATTRIBUTE.containsMatchIn(attributes),
    )
}

/** Masks each complete details source range with an equal-length HTML comment parser block. */
internal fun markdownDetailsDocument(markdown: String): MarkdownDetailsDocument {
    if (markdown.isEmpty()) return MarkdownDetailsDocument(markdown, emptyList())
    val root = org.intellij.markdown.parser.MarkdownParser(
        org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor(),
    ).buildMarkdownTreeFromString(markdown)
    val htmlBlocks = buildList {
        fun visit(node: ASTNode) {
            if (node.type == org.intellij.markdown.MarkdownElementTypes.HTML_BLOCK) add(node)
            node.children.forEach(::visit)
        }
        visit(root)
    }
    val blocks = htmlBlocks.mapNotNull { markdownDetailsBlock(markdown, it) }
        .sortedBy(MarkdownDetailsBlock::startOffset)
        .fold(mutableListOf<MarkdownDetailsBlock>()) { accepted, next ->
            if (accepted.lastOrNull()?.endOffset?.let { it > next.startOffset } != true) accepted += next
            accepted
        }
    if (blocks.isEmpty()) return MarkdownDetailsDocument(markdown, emptyList())

    val masked = markdown.toCharArray()
    blocks.forEachIndexed { index, block ->
        val marker = "<!--d$index-->"
        for (offset in block.startOffset until block.endOffset) {
            if (masked[offset] != '\n' && masked[offset] != '\r') masked[offset] = ' '
        }
        marker.forEachIndexed { offset, character ->
            if (block.startOffset + offset < block.endOffset) masked[block.startOffset + offset] = character
        }
    }
    return MarkdownDetailsDocument(masked.concatToString(), blocks)
}

private val DETAILS_BLOCK = Regex(
    """^\s*<details\b([^>]*)>\s*<summary\b[^>]*>(.*?)</summary\s*>(.*?)</details\s*>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val DETAILS_OPEN_ATTRIBUTE = Regex("(?:^|\\s)open(?:\\s|=|$)", RegexOption.IGNORE_CASE)
