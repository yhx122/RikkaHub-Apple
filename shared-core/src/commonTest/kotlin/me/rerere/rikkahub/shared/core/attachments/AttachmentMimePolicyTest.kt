package me.rerere.rikkahub.shared.core.attachments

import kotlin.test.Test
import kotlin.test.assertEquals

class AttachmentMimePolicyTest {
    @Test
    fun documentViewerFallbacksIdentifyCommonOfficeAndPublicationFormats() {
        assertEquals("application/vnd.openxmlformats-officedocument.presentationml.presentation", attachmentFallbackMimeType("slides.PPTX"))
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", attachmentFallbackMimeType("budget.xlsx"))
        assertEquals("application/epub+zip", attachmentFallbackMimeType("book.epub"))
        assertEquals("application/zip", attachmentFallbackMimeType("archive.zip"))
        assertEquals("application/octet-stream", attachmentFallbackMimeType("unknown.bin"))
    }
}
