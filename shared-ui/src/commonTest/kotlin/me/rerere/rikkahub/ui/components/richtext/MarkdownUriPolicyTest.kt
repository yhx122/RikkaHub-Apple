package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownUriPolicyTest {
    @Test
    fun allowsCommonWebAndMailLinks() {
        assertTrue(isSafeMarkdownUri("https://example.com/path?q=search#result"))
        assertTrue(isSafeMarkdownUri("HTTP://example.com"))
        assertTrue(isSafeMarkdownUri("mailto:person@example.com?subject=Hello"))
    }

    @Test
    fun rejectsExecutableLocalAndMalformedLinks() {
        listOf(
            "javascript:alert(1)",
            "data:text/html,hello",
            "file:///etc/passwd",
            "content://private/item",
            "ftp://example.com/file",
            "https:example.com",
            "https:///missing-host",
            "https://user:password@example.com",
            "mailto:not-an-address",
            "https://example.com/a b",
        ).forEach { uri -> assertFalse(isSafeMarkdownUri(uri), uri) }
    }

    @Test
    fun reportsBlockedAndFailedOpenFeedback() {
        assertEquals("链接地址不安全，未打开", markdownUriOpenFailureMessage(uriAllowed = false, openFailed = false))
        assertEquals("无法打开此链接", markdownUriOpenFailureMessage(uriAllowed = true, openFailed = true))
        assertEquals(null, markdownUriOpenFailureMessage(uriAllowed = true, openFailed = false))
    }
}
