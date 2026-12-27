package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

class RichTextHelpersTest {
    @Test
    fun markdownPreviewLineRemovesCommonFormattingAndKeepsLinkLabel() {
        assertEquals(
            "Title bold label next",
            markdownPreviewLine("## Title **bold** [label](https://example.com)\n> next"),
        )
    }

    @Test
    fun markdownPreviewLineCapsTheResult() {
        assertEquals("abc", markdownPreviewLine("abcdef", maxLength = 3))
    }

    @Test
    fun citationDecorationRecognizesCitationLinks() {
        assertEquals(
            CitationDecoration.Render(domain = "example.org", id = "a1b2c3"),
            citationDecoration("citation,example.org", "a1b2c3"),
        )
    }

    @Test
    fun citationDecorationLeavesOtherLinksAloneAndSuppressesInvalidCitationIds() {
        assertEquals(CitationDecoration.NotCitation, citationDecoration("source", "a1b2c3"))
        assertEquals(
            CitationDecoration.SuppressInvalidCitation,
            citationDecoration("citation,example.org", "short"),
        )
    }
}
