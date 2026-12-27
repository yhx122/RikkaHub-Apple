package me.rerere.rikkahub.ui.components.richtext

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
    val trimmed = row.trim().removePrefix("|").removeSuffix("|")
    if (trimmed.isBlank()) return emptyList()
    return trimmed.split('|').map(String::trim)
}
