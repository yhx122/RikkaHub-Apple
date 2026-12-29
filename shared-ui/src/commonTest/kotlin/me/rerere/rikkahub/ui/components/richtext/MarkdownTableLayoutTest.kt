package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

class MarkdownTableLayoutTest {
    @Test
    fun widthTracksGfmColumnCountWithoutStretchingSmallTables() {
        assertEquals(1f, markdownTableWidthMultiplier("| A | B |\n|---|---|\n| 1 | 2 |"))
        assertEquals(2f, markdownTableWidthMultiplier("| A | B | C | D | E | F |\n|---|---|---|---|---|---|"))
    }

    @Test
    fun alignmentMarkersAndOuterPipesDoNotChangeColumnCount() {
        assertEquals(
            4,
            markdownTableColumnCount("| Left | Center | Right | Value |\n|:---|:---:|---:|---|\n| a | b | c | d |"),
        )
    }

    @Test
    fun escapedLiteralPipesStayInsideTheirTableCell() {
        val table = "| Header | Value |\n|---|---|\n| left\\|right | one |"

        assertEquals(2, markdownTableColumnCount(table))
        assertEquals(1f, markdownTableWidthMultiplier(table))
    }

    @Test
    fun longUnbrokenCellContentExpandsScrollableTableWidth() {
        val url = "https://example.com/" + "a".repeat(80)
        val table = "| Link | Note |\n|---|---|\n| $url | readable text |"

        assertEquals(url.length / 40f, markdownTableWidthMultiplier(table))
        assertEquals(url.length, markdownTableLongestUnbrokenCellLength(table))
    }

    @Test
    fun ordinaryProseDoesNotExpandTableBeyondItsColumnCount() {
        val table = "| Summary | Notes |\n|---|---|\n| a readable sentence with several words | more normal text |"

        assertEquals(1f, markdownTableWidthMultiplier(table))
    }

    @Test
    fun narrowViewportsGiveMultiColumnTablesScrollableMinimumWidth() {
        val table = "| Name | Status | Notes |\n|---|---|---|\n| Alpha | Ready | readable value |"

        assertEquals(1.05f, markdownTableWidthMultiplier(table, viewportWidthDp = 320f))
        assertEquals(1f, markdownTableWidthMultiplier(table, viewportWidthDp = 360f))
    }

    @Test
    fun malformedOrEmptyTableContentStillGetsUsableViewportWidth() {
        assertEquals(1, markdownTableColumnCount(""))
        assertEquals(1f, markdownTableWidthMultiplier(""))
    }

    @Test
    fun scrollViewportHasVoiceOverHint() {
        kotlin.test.assertTrue(MARKDOWN_TABLE_SCROLL_DESCRIPTION.contains("左右滚动"))
        kotlin.test.assertTrue(MARKDOWN_TABLE_SCROLL_DESCRIPTION.contains("全部列"))
    }

    @Test
    fun tableRowsAnnounceColumnNamesAndValues() {
        val table = "| Name | Detail |\n|---|---|\n| Alpha | value\\|tail |"

        assertEquals("表格列：Name，Detail", markdownTableHeaderAccessibilityLabel(table))
        assertEquals("第 1 行，Name：Alpha，Detail：value|tail", markdownTableRowAccessibilityLabel(table, 1))
        assertEquals(null, markdownTableRowAccessibilityLabel(table, 2))
    }

    @Test
    fun tableCopyUsesOnlyTheSelectedTableSource() {
        val source = "Before.\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\nBetween.\n\n| X | Y |\n|---|---|\n| 3 | 4 |\n"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val tables = findNodes(root) { it.type == GFMElementTypes.TABLE }

        assertEquals(2, tables.size)
        val secondTable = assertNotNull(markdownTableSource(source, tables[1]))
        assertEquals("| X | Y |\n|---|---|\n| 3 | 4 |", secondTable)
        assertEquals("复制表格", markdownTableCopyLabel(copied = false))
        assertEquals("已复制表格", markdownTableCopyLabel(copied = true))
    }

    private fun findNodes(
        node: org.intellij.markdown.ast.ASTNode,
        predicate: (org.intellij.markdown.ast.ASTNode) -> Boolean,
    ): List<org.intellij.markdown.ast.ASTNode> =
        buildList {
            if (predicate(node)) add(node)
            node.children.forEach { addAll(findNodes(it, predicate)) }
        }
}
