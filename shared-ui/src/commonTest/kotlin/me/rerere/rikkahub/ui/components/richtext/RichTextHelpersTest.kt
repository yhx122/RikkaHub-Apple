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
    fun markdownPreviewKeepsLabelWhenBoundedScanCutsOffLongLinkDestination() {
        val destination = "https://example.com/" + "a".repeat(3_000)

        assertEquals("Reference read more", markdownPreviewLine("Reference [read more]($destination)", maxLength = 50))
    }

    @Test
    fun citationDecorationRecognizesCitationLinks() {
        assertEquals(
            CitationDecoration.Render(domain = "example.org", id = "a1b2c3"),
            citationDecoration("citation,example.org", "a1b2c3"),
        )
    }

    @Test
    fun citationDecorationSupportsOnlySafeHttpsSourceUrls() {
        assertEquals(
            CitationDecoration.RenderUrl("example.org", "https://example.org/article"),
            citationDecoration("citation,example.org", "https://example.org/article"),
        )
        assertEquals(
            CitationDecoration.SuppressInvalidCitation,
            citationDecoration("citation,example.org", "http://example.org/article"),
        )
        assertEquals(
            CitationDecoration.SuppressInvalidCitation,
            citationDecoration("citation,example.org", "https://user:pass@example.org/article"),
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

    @Test
    fun markdownUriPolicyAllowsWebAndEmailSchemesCaseInsensitively() {
        assertEquals(true, isSafeMarkdownUri("https://example.com/path"))
        assertEquals(true, isSafeMarkdownUri("HTTP://example.com"))
        assertEquals(true, isSafeMarkdownUri("mailto:person@example.com"))
        assertEquals(true, isSafeMarkdownUri("mailto:person@example.com?subject=Hello%20there"))
    }

    @Test
    fun markdownUriPolicyRejectsRelativeAndNonWebSchemes() {
        assertEquals(false, isSafeMarkdownUri("/relative/path"))
        assertEquals(false, isSafeMarkdownUri("#section"))
        assertEquals(false, isSafeMarkdownUri("javascript:alert(1)"))
        assertEquals(false, isSafeMarkdownUri("data:text/html,hello"))
    }

    @Test
    fun markdownUriPolicyRejectsMalformedHostsCredentialsAndControlCharacters() {
        assertEquals(false, isSafeMarkdownUri("http:example.com"))
        assertEquals(false, isSafeMarkdownUri("https://"))
        assertEquals(false, isSafeMarkdownUri("https://user:password@example.com"))
        assertEquals(false, isSafeMarkdownUri("https://example.com\r\njavascript:alert(1)"))
        assertEquals(false, isSafeMarkdownUri("mailto:not-an-address"))
        assertEquals(false, isSafeMarkdownUri("mailto:person@?subject=Hello"))
        assertEquals(false, isSafeMarkdownUri("mailto:@example.com"))
        assertEquals(false, isSafeMarkdownUri("mailto:person@@example.com"))
        assertEquals(false, isSafeMarkdownUri("//example.com/path"))
        assertEquals(false, isSafeMarkdownUri("custom-scheme:value"))
    }

    @Test
    fun markdownUriOpenFailureHasSafeAccessibleFeedback() {
        assertEquals("链接地址不安全，未打开", markdownUriOpenFailureMessage(uriAllowed = false, openFailed = false))
        assertEquals("无法打开此链接", markdownUriOpenFailureMessage(uriAllowed = true, openFailed = true))
        assertEquals(null, markdownUriOpenFailureMessage(uriAllowed = true, openFailed = false))
    }
}
