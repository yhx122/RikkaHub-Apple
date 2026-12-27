package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GfmInlineColorSpansTest {
    @Test
    fun parsesHexAndRgbColorFormsUsedByInlineCode() {
        assertEquals(RgbaColorCode(255, 136, 0, 255), parseMarkdownColorCode("#F80"))
        assertEquals(RgbaColorCode(17, 34, 51, 68), parseMarkdownColorCode("#1234"))
        assertEquals(RgbaColorCode(1, 2, 3, 255), parseMarkdownColorCode("rgb(1, 2, 3)"))
        assertEquals(RgbaColorCode(10, 20, 30, 128), parseMarkdownColorCode("rgba(10,20,30,0.5)"))
    }

    @Test
    fun rejectsOutOfRangeChannelsAndAlpha() {
        assertNull(parseMarkdownColorCode("rgb(256, 2, 3)"))
        assertNull(parseMarkdownColorCode("rgba(1, 2, 3, 1.1)"))
    }

    @Test
    fun extractsColorOnlyFromInlineCodeAndKeepsSourceOffsets() {
        val source = "Use `#F80` here and ```css\n#00FF00\n``` in a fence."

        val spans = gfmInlineColorSpans(source)

        assertEquals(1, spans.size)
        assertEquals(source.indexOf("`#F80`"), spans.single().startOffset)
        assertEquals(RgbaColorCode(255, 136, 0, 255), spans.single().color)
    }

    @Test
    fun decoratesPlainTextColorsButSkipsIssueLikeEntitiesAndCode() {
        val source = "Colors #112233 and rgba(10,20,30,0.5); issue #123, A#334455, &#AABBCC; code `#FFFFFF` and\n\n```css\n#ABCDEF\n```."

        val spans = gfmTextColorSpans(source)

        assertEquals(listOf("#112233", "rgba(10,20,30,0.5)"), spans.map { source.substring(it.startOffset, it.endOffset) })
        assertEquals(listOf(RgbaColorCode(17, 34, 51, 255), RgbaColorCode(10, 20, 30, 128)), spans.map { it.color })
    }
}
