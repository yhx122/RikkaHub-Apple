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

internal fun markdownTableHeaderAccessibilityLabel(content: String?): String? =
    markdownTableRows(content).firstOrNull()?.let { cells ->
        "表格列：${cells.mapIndexed { index, label ->
            decodeTableCell(label).ifBlank { "第 ${index + 1} 列" }
        }.joinToString("，")}"
    }

/** The renderer supplies body row indices starting at one, after the header row. */
internal fun markdownTableRowAccessibilityLabel(content: String?, rowIndex: Int): String? {
    if (rowIndex < 1) return null
    val rows = markdownTableRows(content)
    val header = rows.firstOrNull() ?: return null
    val row = rows.getOrNull(rowIndex) ?: return null
    val values = header.mapIndexed { column, label ->
        val columnName = decodeTableCell(label).ifBlank { "第 ${column + 1} 列" }
        "$columnName：${decodeTableCell(row.getOrNull(column).orEmpty())}"
    }
    return "第 $rowIndex 行，${values.joinToString("，")}"
}

private fun markdownTableRows(content: String?): List<List<String>> = content.orEmpty()
    .lineSequence()
    .map(String::trim)
    .filter(String::isNotEmpty)
    .map(::tableCells)
    .filterNot(::isAlignmentRow)
    .toList()

private fun decodeTableCell(cell: String): String = cell.replace("\\|", "|")

/** Keeps small tables at viewport width and makes wide columns and unbreakable values scrollable. */
internal fun markdownTableWidthMultiplier(content: String, viewportWidthDp: Float? = null): Float {
    val columnCount = markdownTableColumnCount(content)
    val longestUnbrokenCell = markdownTableLongestUnbrokenCellLength(content)
    val minimumColumnWidthMultiplier = viewportWidthDp
        ?.takeIf { it.isFinite() && it > 0f }
        ?.let { columnCount * MIN_TABLE_COLUMN_WIDTH_DP / it }
        ?: 1f
    return maxOf(
        1f,
        columnCount / 3f,
        longestUnbrokenCell / UNBROKEN_CELL_CHARS_PER_VIEWPORT.toFloat(),
        minimumColumnWidthMultiplier,
    )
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
private const val MIN_TABLE_COLUMN_WIDTH_DP = 112f
