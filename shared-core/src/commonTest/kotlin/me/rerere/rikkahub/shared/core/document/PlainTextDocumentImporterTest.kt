package me.rerere.rikkahub.shared.core.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PlainTextDocumentImporterTest {
    @Test
    fun importsUtf8TextAndNormalizesMediaTypeParameters() {
        val result = PlainTextDocumentImporter.importDocument(
            fileName = "notes.md",
            mediaType = " Text/Markdown; charset=utf-8 ",
            bytes = "# Notes\n你好".encodeToByteArray(),
        )
        val document = assertIs<PlainTextDocumentImportResult.Imported>(result).document
        assertEquals("notes.md", document.fileName)
        assertEquals("text/markdown", document.mediaType)
        assertEquals("# Notes\n你好", document.text)
    }

    @Test
    fun rejectsBinaryMimeOversizeAndInvalidUtf8() {
        assertEquals(
            PlainTextDocumentImportResult.Reason.UNSUPPORTED_MEDIA_TYPE,
            assertIs<PlainTextDocumentImportResult.Rejected>(
                PlainTextDocumentImporter.importDocument("scan.pdf", "application/pdf", byteArrayOf(1)),
            ).reason,
        )
        assertEquals(
            PlainTextDocumentImportResult.Reason.TOO_LARGE,
            assertIs<PlainTextDocumentImportResult.Rejected>(
                PlainTextDocumentImporter.importDocument("notes.txt", "text/plain", byteArrayOf(1, 2), maxBytes = 1),
            ).reason,
        )
        assertEquals(
            PlainTextDocumentImportResult.Reason.INVALID_UTF8,
            assertIs<PlainTextDocumentImportResult.Rejected>(
                PlainTextDocumentImporter.importDocument("notes.txt", "text/plain", byteArrayOf(0xc3.toByte(), 0x28)),
            ).reason,
        )
    }
}
