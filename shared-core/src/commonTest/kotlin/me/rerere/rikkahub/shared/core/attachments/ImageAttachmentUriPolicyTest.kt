package me.rerere.rikkahub.shared.core.attachments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImageAttachmentUriPolicyTest {
    @Test
    fun acceptsHttpAndPlainLocalFileImageUris() {
        assertTrue(isSupportedChatImageUri("file:///private/attachments/photo.heic"))
        assertTrue(isSupportedChatImageUri("https://example.test/photo.jpg"))
        assertTrue(isSupportedChatImageUri("HTTP://example.test/photo.png"))
    }

    @Test
    fun rejectsRemoteFileAuthoritiesAndDecoratedLocalFileUris() {
        assertFalse(isSupportedChatImageUri("file://remote-host/share/photo.png"))
        assertFalse(isSupportedChatImageUri("file:///private/photo.png?token=x"))
        assertFalse(isSupportedChatImageUri("file:///private/photo.png#preview"))
        assertFalse(isSupportedChatImageUri("file:///private/photo.png\\..\\outside.png"))
        assertFalse(isSupportedChatImageUri("file:///private/photo.png\n"))
    }
}
