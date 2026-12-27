package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GfmCitationSpansTest {
    @Test
    fun recognizesHttpsCitationAndKeepsOrdinaryLinksOutOfCitationRendering() {
        val source = "[citation,example.org](https://example.org/article) and [read](https://example.org)"

        val citations = gfmCitationSpans(source)

        assertEquals(1, citations.size)
        assertEquals(
            CitationDecoration.RenderUrl("example.org", "https://example.org/article"),
            citations.single().decoration,
        )
        assertEquals(source.indexOf("[citation"), citations.single().startOffset)
    }

    @Test
    fun legacyIdsKeepTheirRealLabelButInvalidDestinationsAreSuppressed() {
        val citations = gfmCitationSpans(
            "[citation,example.org](abc123) [citation,example.net](javascript:alert(1))",
        )

        assertEquals(2, citations.size)
        assertEquals(CitationDecoration.Render("example.org", "abc123"), citations[0].decoration)
        assertEquals(CitationDecoration.SuppressInvalidCitation, citations[1].decoration)
    }

    @Test
    fun codeSpansAndFencesDoNotProduceCitationLinks() {
        val source = "`[citation,inline](https://example.org)`\n\n```md\n[citation,block](https://example.org)\n```"

        assertTrue(gfmCitationSpans(source).isEmpty())
    }
}
