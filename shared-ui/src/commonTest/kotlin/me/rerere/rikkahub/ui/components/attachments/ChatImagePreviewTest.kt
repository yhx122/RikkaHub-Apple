package me.rerere.rikkahub.ui.components.attachments

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatImagePreviewTest {
    @Test
    fun acceptsOnlyPrivateFileAndHttpSchemes() {
        assertEquals(true, isSupportedChatImageUri("file:///private/attachments/photo.heic"))
        assertEquals(true, isSupportedChatImageUri("https://example.test/photo.jpg"))
        assertEquals(true, isSupportedChatImageUri("HTTP://example.test/photo.png"))
        assertEquals(false, isSupportedChatImageUri("content://media/photo"))
        assertEquals(false, isSupportedChatImageUri("data:image/png;base64,AAAA"))
        assertEquals(false, isSupportedChatImageUri("javascript:alert(1)"))
        assertEquals(false, isSupportedChatImageUri("/private/photo.png"))
    }
}
