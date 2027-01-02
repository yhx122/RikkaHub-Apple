package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.attachments.isSupportedChatImageUri
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatImagePreviewTest {
    @Test
    fun acceptsOnlyPrivateFileAndHttpSchemes() {
        assertEquals(true, isSupportedChatImageUri("file:///private/attachments/photo.heic"))
        assertEquals(true, isSupportedChatImageUri("https://example.test/photo.jpg"))
        assertEquals(true, isSupportedChatImageUri("HTTP://example.test/photo.png"))
        assertEquals(false, isSupportedChatImageUri("file://remote-host/share/photo.png"))
        assertEquals(false, isSupportedChatImageUri("file:///private/photo.png?token=x"))
        assertEquals(false, isSupportedChatImageUri("file:///private/photo.png#preview"))
        assertEquals(false, isSupportedChatImageUri("content://media/photo"))
        assertEquals(true, isSupportedChatImageUri("data:image/png;base64,AAAA"))
        assertEquals(false, isSupportedChatImageUri("data:image/svg+xml;base64,PHN2Zz4="))
        assertEquals(false, isSupportedChatImageUri("javascript:alert(1)"))
        assertEquals(false, isSupportedChatImageUri("/private/photo.png"))
    }
}
