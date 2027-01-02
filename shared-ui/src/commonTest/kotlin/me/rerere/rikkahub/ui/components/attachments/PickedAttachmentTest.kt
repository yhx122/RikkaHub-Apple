package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PickedAttachmentTest {
    @Test
    fun photoPickerSizePolicyMatchesLocalImageResolvers() {
        assertEquals(false, isValidPickedImageSize(0))
        assertEquals(true, isValidPickedImageSize(1))
        assertEquals(true, isValidPickedImageSize(MAX_PICKED_IMAGE_BYTES.toLong()))
        assertEquals(false, isValidPickedImageSize(MAX_PICKED_IMAGE_BYTES.toLong() + 1))
    }

    @Test
    fun photoAttachmentKeepsSuggestedDisplayNameButUsesDetectedFormatExtension() {
        assertEquals("IMG_2048.jpg", safePhotoAttachmentFileName("IMG_2048.HEIC", "jpg"))
        assertEquals("shared-photo.png", safePhotoAttachmentFileName("/unsafe/shared-photo.jpeg", "png"))
        assertEquals("Photo.heic", safePhotoAttachmentFileName(null, "heic"))
        assertEquals("Photo.jpg", safePhotoAttachmentFileName(".hidden", "jpg"))
    }

    @Test
    fun documentPickerEnforcesSharedDocumentAndImageSizeLimits() {
        assertEquals(false, isValidPickedAttachmentSize(0, "application/pdf"))
        assertEquals(true, isValidPickedAttachmentSize(MAX_PICKED_DOCUMENT_BYTES.toLong(), "application/pdf"))
        assertEquals(false, isValidPickedAttachmentSize(MAX_PICKED_DOCUMENT_BYTES.toLong() + 1, "application/pdf"))
        assertEquals(true, isValidPickedAttachmentSize(MAX_PICKED_IMAGE_BYTES.toLong(), "image/png; charset=binary"))
        assertEquals(false, isValidPickedAttachmentSize(MAX_PICKED_IMAGE_BYTES.toLong() + 1, "image/png"))
    }

    @Test
    fun pickerFailureExplainsWhetherEarlierSelectionsWereKept() {
        assertTrue(attachmentPickerFailureMessage(0, 2).contains("请检查文件访问权限"))
        val partial = attachmentPickerFailureMessage(1, 1)
        assertTrue(partial.contains("已添加的附件已保留"))
        assertTrue(partial.contains("重新选择失败文件"))
    }

    @Test
    fun fallbackMimeTypesKeepTextDocumentsReadableWhenProviderOmitsMetadata() {
        assertEquals("text/plain", attachmentFallbackMimeType("notes.md"))
        assertEquals("application/json", attachmentFallbackMimeType("backup.json"))
        assertEquals("application/octet-stream", attachmentFallbackMimeType("unknown.bin"))
    }

    @Test
    fun convertsPickerResultToDocumentPartWithMetadata() {
        assertEquals(
            ChatPart.Document("file:///private/attachments/a.pdf", "report.pdf", "application/pdf"),
            PickedAttachment("file:///private/attachments/a.pdf", "report.pdf", "application/pdf").toDocumentPart(),
        )
    }

    @Test
    fun rejectsExternalUrlsAndIncompleteMetadata() {
        assertFailsWith<IllegalArgumentException> {
            PickedAttachment("https://example.com/report.pdf", "report.pdf", "application/pdf").toDocumentPart()
        }
        assertFailsWith<IllegalArgumentException> {
            PickedAttachment("file:///private/attachments/a.pdf", " ", "application/pdf").toDocumentPart()
        }
    }
}
