package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.ast.ASTNode

internal data class MarkdownDetailsBlock(
    val summary: String,
    val body: String,
    val initiallyOpen: Boolean,
)

/** Reads the original GFM/BetterText HTML details block without modifying its Markdown body. */
internal fun markdownDetailsBlock(content: String, node: ASTNode): MarkdownDetailsBlock? {
    val start = node.startOffset
    val end = node.endOffset
    if (start < 0 || end < start || end > content.length) return null
    val raw = content.substring(start, end)
    val match = DETAILS_BLOCK.matchEntire(raw) ?: return null
    val attributes = match.groupValues[1]
    val summary = match.groupValues[2].trim()
    val body = match.groupValues[3].trim('\r', '\n')
    if (summary.isEmpty()) return null
    return MarkdownDetailsBlock(
        summary = summary,
        body = body,
        initiallyOpen = DETAILS_OPEN_ATTRIBUTE.containsMatchIn(attributes),
    )
}

private val DETAILS_BLOCK = Regex(
    """^\s*<details\b([^>]*)>\s*<summary\b[^>]*>(.*?)</summary\s*>(.*?)</details\s*>\s*$""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val DETAILS_OPEN_ATTRIBUTE = Regex("(?:^|\\s)open(?:\\s|=|$)", RegexOption.IGNORE_CASE)
