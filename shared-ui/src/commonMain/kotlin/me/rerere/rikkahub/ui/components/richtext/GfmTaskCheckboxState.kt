package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.ast.ASTNode

/** Reads the GFM task marker without turning message content into editable state. */
internal fun markdownTaskCheckboxState(content: String, node: ASTNode): Boolean? {
    val start = node.startOffset
    val end = node.endOffset
    if (start < 0 || end < start || end > content.length) return null
    return when (content.substring(start, end).trim().removePrefix("[").removeSuffix("]").trim().lowercase()) {
        "x" -> true
        "" -> false
        else -> null
    }
}

internal fun taskCheckboxStateDescription(checked: Boolean): String =
    if (checked) "任务已完成，只读" else "任务未完成，只读"
