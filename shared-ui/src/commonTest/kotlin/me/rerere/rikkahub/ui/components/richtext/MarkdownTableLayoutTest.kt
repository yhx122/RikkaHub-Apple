package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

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
    fun malformedOrEmptyTableContentStillGetsUsableViewportWidth() {
        assertEquals(1, markdownTableColumnCount(""))
        assertEquals(1f, markdownTableWidthMultiplier(""))
    }

    @Test
    fun scrollViewportHasVoiceOverHint() {
        kotlin.test.assertTrue(MARKDOWN_TABLE_SCROLL_DESCRIPTION.contains("左右滚动"))
        kotlin.test.assertTrue(MARKDOWN_TABLE_SCROLL_DESCRIPTION.contains("全部列"))
    }
}
