package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode

/** Visible and screen-reader feedback for the code-only clipboard action. */
internal fun codeBlockCopyLabel(copied: Boolean): String = if (copied) "已复制代码" else "复制代码"

/** Markdown's code renderer already supplies the fence-free payload; preserve it verbatim. */
internal fun codeBlockClipboardText(content: String): String = content

/** Language read from the fenced-code info string for screen-reader copy actions. */
internal fun markdownCodeBlockLanguage(content: String, node: ASTNode): String? {
    fun findLanguage(current: ASTNode): String? {
        if (current.type == MarkdownTokenTypes.FENCE_LANG) {
            return content.substring(current.startOffset, current.endOffset)
                .trim()
                .takeWhile { !it.isWhitespace() }
                .takeIf(String::isNotBlank)
        }
        return current.children.firstNotNullOfOrNull(::findLanguage)
    }
    return findLanguage(node)
}

internal fun codeBlockCopyAccessibilityDescription(language: String?, copied: Boolean): String {
    val codeLabel = language?.takeIf(String::isNotBlank)?.let { "$it 代码" } ?: "代码"
    return if (copied) "已复制$codeLabel" else "复制$codeLabel"
}
