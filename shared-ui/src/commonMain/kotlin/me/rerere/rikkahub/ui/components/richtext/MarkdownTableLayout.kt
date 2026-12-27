package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.ast.ASTNode

internal const val MARKDOWN_TABLE_SCROLL_DESCRIPTION = "Markdown 表格，可左右滚动查看全部列"

internal fun markdownTableSource(content: String, node: ASTNode): String? {
    val start = node.startOffset
    val end = node.endOffset
    if (start < 0 || end < start || end > content.length) return null
    return content.substring(start, end).takeIf(String::isNotBlank)
}

internal fun markdownTableCopyLabel(copied: Boolean): String = if (copied) "已复制表格" else "复制表格"

/** Keeps small tables at viewport width and makes wide columns and unbreakable values scrollable. */
internal fun markdownTableWidthMultiplier(content: String): Float {
    val columnCount = markdownTableColumnCount(content)
    val longestUnbrokenCell = markdownTableLongestUnbrokenCellLength(content)
    return maxOf(1f, columnCount / 3f, longestUnbrokenCell / UNBROKEN_CELL_CHARS_PER_VIEWPORT.toFloat())
}

internal fun markdownTableLongestUnbrokenCellLength(content: String): Int =
    content.lineSequence()
        .map(::tableCells)
        .filterNot(::isAlignmentRow)
        .flatMap { cells -> cells.asSequence() }
        .flatMap { cell -> cell.split(Regex("\\s+")).asSequence() }
        .maxOfOrNull(String::length) ?: 0

internal fun markdownTableColumnCount(content: String): Int {
    val rows = content.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    val separator = rows.firstOrNull { isAlignmentRow(tableCells(it)) }
    val source = separator ?: rows.firstOrNull() ?: return 1
    return tableCells(source).size.coerceAtLeast(1)
}

private fun isAlignmentRow(cells: List<String>): Boolean =
    cells.isNotEmpty() && cells.all { cell -> cell.matches(TABLE_ALIGNMENT_CELL) }

private fun tableCells(row: String): List<String> {
    val trimmed = row.trim()
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var escaped = false
    trimmed.forEach { character ->
        when {
            escaped -> {
                cell.append(character)
                escaped = false
            }
            character == '\\' -> {
                cell.append(character)
                escaped = true
            }
            character == '|' -> {
                cells += cell.toString().trim()
                cell.clear()
            }
            else -> cell.append(character)
        }
    }
    cells += cell.toString().trim()
    if (trimmed.startsWith('|')) cells.removeAt(0)
    if (hasUnescapedTrailingPipe(trimmed) && cells.isNotEmpty()) cells.removeAt(cells.lastIndex)
    return cells
}

private fun hasUnescapedTrailingPipe(row: String): Boolean {
    if (!row.endsWith('|')) return false
    var backslashes = 0
    for (index in row.lastIndex - 1 downTo 0) {
        if (row[index] != '\\') break
        backslashes++
    }
    return backslashes % 2 == 0
}

private val TABLE_ALIGNMENT_CELL = Regex(":?-{3,}:?")
private const val UNBROKEN_CELL_CHARS_PER_VIEWPORT = 40
