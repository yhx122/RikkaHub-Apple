package me.rerere.rikkahub.ui.components.attachments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttachmentOpenPolicyTest {
    @Test
    fun onlyFileUrlsReachNativeCanonicalRootValidation() {
        assertTrue(isLocalAttachmentFileUri("file:///private/app/Attachments/item.pdf"))
        assertFalse(isLocalAttachmentFileUri("https://example.test/item.pdf"))
        assertFalse(isLocalAttachmentFileUri("file:/private/app/item.pdf"))
        assertFalse(isLocalAttachmentFileUri("file:///private/app/item.pdf\n"))
    }

    @Test
    fun mediaPolicyRejectsRemoteDecoratedAndNonFileUris() {
        assertTrue(isSupportedLocalMediaUri("file:///private/app/Attachments/clip.mp4"))
        assertFalse(isSupportedLocalMediaUri("https://example.test/clip.mp4"))
        assertFalse(isSupportedLocalMediaUri("data:video/mp4;base64,abc"))
        assertFalse(isSupportedLocalMediaUri("file:///private/app/Attachments/clip.mp4?token=x"))
        assertFalse(isSupportedLocalMediaUri("file:///private/app/Attachments/clip.mp4#fragment"))
    }
}
