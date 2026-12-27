package me.rerere.rikkahub.shared.core.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StructuredDocumentTextImporterTest {
    @Test
    fun routesByMimeAndPreservesFileCitationLabel() {
        val importer = StructuredDocumentTextImporter(
            mapOf(StructuredDocumentFormat.PDF to StructuredDocumentParser { "real extracted text" }),
        )

        val result = importer.importDocument("report.pdf", "application/pdf", byteArrayOf(1, 2))

        val parsed = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("report.pdf", parsed.fileName)
        assertEquals(StructuredDocumentFormat.PDF, parsed.format)
        assertEquals("real extracted text", parsed.text)
        assertFalse(parsed.truncated)
    }

    @Test
    fun distinguishesUnsupportedFormatAndMissingParser() {
        val importer = StructuredDocumentTextImporter(emptyMap())

        assertEquals(
            DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.PARSER_UNAVAILABLE),
            importer.importDocument("book.epub", "application/epub+zip", byteArrayOf(1)),
        )
        assertEquals(
            DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.UNSUPPORTED_FORMAT),
            importer.importDocument("archive.zip", "application/zip", byteArrayOf(1)),
        )
    }

    @Test
    fun enforcesInputAndReportsOutputTruncation() {
        val importer = StructuredDocumentTextImporter(
            mapOf(StructuredDocumentFormat.DOCX to StructuredDocumentParser { "abcdef" }),
            maxInputBytes = 2,
            maxOutputCharacters = 4,
        )

        assertEquals(
            DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.TOO_LARGE),
            importer.importDocument("x.docx", StructuredDocumentFormat.DOCX.mediaType, byteArrayOf(1, 2, 3)),
        )
        val parsed = assertIs<DocumentTextParseResult.Parsed>(
            importer.importDocument("x.docx", StructuredDocumentFormat.DOCX.mediaType, byteArrayOf(1)),
        ).document
        assertEquals("abcd", parsed.text)
        assertTrue(parsed.truncated)
    }

    @Test
    fun reportsParserFailureWithoutInventingContent() {
        val importer = StructuredDocumentTextImporter(
            mapOf(StructuredDocumentFormat.PPTX to StructuredDocumentParser { error("broken package") }),
        )

        assertEquals(
            DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.PARSE_FAILED),
            importer.importDocument("slides.pptx", StructuredDocumentFormat.PPTX.mediaType, byteArrayOf(1)),
        )
    }
}
