package me.rerere.rikkahub.shared.core.attachments

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AttachmentMimePolicyTest {
    @Test
    fun documentViewerFallbacksIdentifyCommonOfficeAndPublicationFormats() {
        assertEquals("application/vnd.openxmlformats-officedocument.presentationml.presentation", attachmentFallbackMimeType("slides.PPTX"))
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", attachmentFallbackMimeType("budget.xlsx"))
        assertEquals("application/epub+zip", attachmentFallbackMimeType("book.epub"))
        assertEquals("application/zip", attachmentFallbackMimeType("archive.zip"))
        assertEquals("application/octet-stream", attachmentFallbackMimeType("unknown.bin"))
    }

    @Test
    fun isoBmffHeaderClassifierRecognizesSupportedVideoBrands() {
        assertEquals("video/mp4", videoMimeTypeFromIsoBmffHeader(ftypHeader("isom")))
        assertEquals("video/mp4", videoMimeTypeFromIsoBmffHeader(ftypHeader("M4V ")))
        assertEquals("video/quicktime", videoMimeTypeFromIsoBmffHeader(ftypHeader("qt  ")))
    }

    @Test
    fun isoBmffHeaderClassifierRejectsNonFtypAndUnsupportedBrands() {
        assertNull(videoMimeTypeFromIsoBmffHeader(ByteArray(32)))
        assertNull(videoMimeTypeFromIsoBmffHeader(ftypHeader("nope")))
        assertNull(videoMimeTypeFromIsoBmffHeader("not ftyp".encodeToByteArray()))
    }

    @Test
    fun videoFallbackMimeTypesIdentifySupportedContainerExtensions() {
        assertEquals("video/mp4", attachmentFallbackMimeType("clip.m4v"))
        assertEquals("video/webm", attachmentFallbackMimeType("clip.webm"))
        assertEquals("video/x-matroska", attachmentFallbackMimeType("clip.mkv"))
        assertEquals("video/x-msvideo", attachmentFallbackMimeType("clip.avi"))
    }

    @Test
    fun commonAudioExtensionsHaveFallbackTypesForDocumentRouting() {
        assertEquals("audio/mp4", attachmentFallbackMimeType("recording.m4a"))
        assertEquals("audio/mp4", attachmentFallbackMimeType("recording.mp4a"))
        assertEquals("audio/aac", attachmentFallbackMimeType("recording.aac"))
        assertEquals("audio/ogg", attachmentFallbackMimeType("recording.opus"))
        assertEquals("audio/flac", attachmentFallbackMimeType("recording.flac"))
    }

    private fun ftypHeader(brand: String): ByteArray = ByteArray(32).also { bytes ->
        "ftyp".encodeToByteArray().copyInto(bytes, destinationOffset = 4)
        brand.encodeToByteArray().copyInto(bytes, destinationOffset = 8)
    }
}
