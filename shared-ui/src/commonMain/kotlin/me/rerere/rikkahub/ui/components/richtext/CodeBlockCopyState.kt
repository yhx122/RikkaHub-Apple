package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode

/** Visible and screen-reader feedback for the code-only clipboard action. */
internal fun codeBlockCopyLabel(copied: Boolean): String = if (copied) "已复制代码" else "复制代码"

/** Markdown's code renderer already supplies the fence-free payload; preserve it verbatim. */
internal fun codeBlockClipboardText(content: String): String = content

internal const val CODE_BLOCK_COLLAPSED_LINE_COUNT = 16

internal fun codeBlockPreviewContent(content: String, expanded: Boolean): String {
    if (expanded || content.lineSequence().count() <= CODE_BLOCK_COLLAPSED_LINE_COUNT) return content
    return content.lineSequence().take(CODE_BLOCK_COLLAPSED_LINE_COUNT).joinToString("\n")
}

internal fun codeBlockCanCollapse(content: String): Boolean =
    content.lineSequence().count() > CODE_BLOCK_COLLAPSED_LINE_COUNT

internal fun codeBlockLineCount(content: String): Int = content.lineSequence().count()

internal fun codeBlockRemainingLineCount(content: String): Int =
    (codeBlockLineCount(content) - CODE_BLOCK_COLLAPSED_LINE_COUNT).coerceAtLeast(0)

internal fun codeBlockExpandLabel(expanded: Boolean, remainingLines: Int): String =
    if (expanded) "收起代码" else "展开剩余 $remainingLines 行"

internal fun codeBlockExpandStateDescription(content: String, expanded: Boolean): String {
    val lineCount = codeBlockLineCount(content)
    return if (expanded) {
        "代码已展开，共 $lineCount 行"
    } else {
        "代码已折叠，当前显示 $CODE_BLOCK_COLLAPSED_LINE_COUNT 行，剩余 ${codeBlockRemainingLineCount(content)} 行"
    }
}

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

/** Maps common Markdown fence aliases onto the language identifiers supported by Highlights. */
internal fun syntaxHighlightLanguage(language: String?): String? = when (language?.trim()?.lowercase()) {
    "c" -> "c"
    "c++", "cpp", "cxx", "cc" -> "cpp"
    "dart" -> "dart"
    "java" -> "java"
    "kotlin", "kt", "kts" -> "kotlin"
    "rust", "rs" -> "rust"
    "c#", "csharp", "cs" -> "csharp"
    "coffeescript", "coffee" -> "coffeescript"
    "javascript", "js", "jsx", "node" -> "javascript"
    "typescript", "ts", "tsx" -> "typescript"
    "perl", "pl" -> "perl"
    "python", "py" -> "python"
    "ruby", "rb" -> "ruby"
    "shell", "sh", "bash", "zsh", "console" -> "shell"
    "swift" -> "swift"
    "go", "golang" -> "go"
    "php" -> "php"
    else -> null
}

internal fun codeBlockCopyAccessibilityDescription(language: String?, copied: Boolean): String {
    val codeLabel = language?.takeIf(String::isNotBlank)?.let { "$it 代码" } ?: "代码"
    return if (copied) "已复制$codeLabel" else "复制$codeLabel"
}
