package me.rerere.rikkahub.shared.core.attachments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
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

    @Test
    fun decodesOnlyAllowedBoundedCanonicalRasterDataUris() {
        val decoded = decodeChatImageDataUri("data:image/PNG;base64,iVBORw0KGgo=")
        assertEquals("image/png", decoded?.mimeType)
        assertContentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a), decoded?.bytes)
        assertTrue(isSupportedChatImageUri("data:image/jpeg;base64,/9j/2Q=="))
        assertTrue(isSupportedChatImageUri("data:image/gif;base64,R0lGODlh"))
        assertTrue(isSupportedChatImageUri("data:image/webp;base64,UklGRg=="))
    }

    @Test
    fun rejectsDataUriParametersUnsupportedMimeAndMalformedOrOversizedBase64() {
        listOf(
            "data:image/svg+xml;base64,PHN2Zz4=",
            "data:image/avif;base64,AAAA",
            "data:image/png;charset=utf-8;base64,AAAA",
            "data:image/png;base64,AA==,AAAA",
            "data:image/png;base64,AA%3D%3D",
            "data:image/png;base64,AB==", // non-zero discarded padding bits
            "data:image/png;base64,A===",
            "data:image/png;base64,",
        ).forEach { assertFalse(isSupportedChatImageUri(it), it) }
        val tooLarge = "data:image/png;base64," + "A".repeat(33_554_436)
        assertFalse(isSupportedChatImageUri(tooLarge))
    }
}
