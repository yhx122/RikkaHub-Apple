package me.rerere.rikkahub.ui.components.richtext

internal const val MARKDOWN_TABLE_SCROLL_DESCRIPTION = "Markdown 表格，可左右滚动查看全部列"

/** Keeps small tables at viewport width and gives wider GFM tables room for every column. */
internal fun markdownTableWidthMultiplier(content: String): Float {
    val columnCount = markdownTableColumnCount(content)
    return maxOf(1f, columnCount / 3f)
}

internal fun markdownTableColumnCount(content: String): Int {
    val rows = content.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    val separator = rows.firstOrNull { row ->
        val cells = tableCells(row)
        cells.isNotEmpty() && cells.all { cell -> cell.matches(Regex(":?-{3,}:?")) }
    }
    val source = separator ?: rows.firstOrNull() ?: return 1
    return tableCells(source).size.coerceAtLeast(1)
}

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
