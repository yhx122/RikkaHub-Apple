package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PickedAttachmentTest {
    @Test
    fun photoPickerSizePolicyMatchesLocalImageResolvers() {
        assertEquals(false, isValidPickedImageSize(0))
        assertEquals(true, isValidPickedImageSize(1))
        assertEquals(true, isValidPickedImageSize(MAX_PICKED_IMAGE_BYTES.toLong()))
        assertEquals(false, isValidPickedImageSize(MAX_PICKED_IMAGE_BYTES.toLong() + 1))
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
