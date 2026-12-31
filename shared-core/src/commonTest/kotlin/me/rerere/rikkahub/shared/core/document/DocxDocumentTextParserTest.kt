package me.rerere.rikkahub.shared.core.document

import io.github.yuroyami.archivekodec.archive.zip.ZipMethod
import io.github.yuroyami.archivekodec.archive.zip.ZipWriter
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.LocalDocumentResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedDocumentPayload
import me.rerere.rikkahub.shared.core.provider.resolveDocumentPrompt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DocxDocumentTextParserTest {
    @Test
    fun extractsParagraphTextInOrderAndKeepsTabsAndBreaks() {
        val result = StructuredDocumentTextImporter(mapOf(StructuredDocumentFormat.DOCX to DocxDocumentTextParser))
            .importDocument("report.docx", StructuredDocumentFormat.DOCX.mediaType, docx())

        val document = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("First & second\tcolumn\ncontinued\nresumed\nFinal paragraph", document.text)
        assertEquals(StructuredDocumentFormat.DOCX, document.format)
        assertTrue("deleted text" !in document.text)
        assertTrue("<w:t>" !in document.text)
    }

    @Test
    fun rejectsUnsafeArchivesMalformedZipAndNonDocxZip() {
        assertFails { DocxDocumentTextParser.extractText(docx(extraPath = "../outside")) }
        assertFails { DocxDocumentTextParser.extractText(byteArrayOf(1, 2, 3)) }
        assertFails { DocxDocumentTextParser.extractText(docx(validContentTypes = false)) }
    }

    @Test
    fun importerAppliesOutputLimitToExtractedDocxText() {
        val result = StructuredDocumentTextImporter(
            mapOf(StructuredDocumentFormat.DOCX to DocxDocumentTextParser),
            maxOutputCharacters = 8,
        ).importDocument("report.docx", StructuredDocumentFormat.DOCX.mediaType, docx())

        val document = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("First & ", document.text)
        assertTrue(document.truncated)
    }

    @Test
    fun providerDocumentAttachmentUsesExtractedDocxText() {
        val archive = docx()
        val prompt = resolveDocumentPrompt(
            ChatPart.Document("file:///private/report.docx", "report.docx", StructuredDocumentFormat.DOCX.mediaType),
            LocalDocumentResolver { _, mediaType -> ResolvedDocumentPayload(archive, mediaType!!) },
        )

        assertTrue("First & second" in prompt)
        assertTrue("Final paragraph" in prompt)
        assertTrue("deleted text" !in prompt)
    }

    @Test
    fun providerPromptClearlyMarksStructuredDocumentContextTruncation() {
        val archive = docx(additionalText = "x".repeat(StructuredDocumentTextImporter.DEFAULT_MAX_OUTPUT_CHARACTERS + 1))
        val prompt = resolveDocumentPrompt(
            ChatPart.Document("file:///private/report.docx", "report.docx", StructuredDocumentFormat.DOCX.mediaType),
            LocalDocumentResolver { _, mediaType -> ResolvedDocumentPayload(archive, mediaType!!) },
        )

        assertTrue("[Document text truncated at the supported context limit; remaining content was not included.]" in prompt)
        val includedTextLength = Regex("x+").findAll(prompt).maxOfOrNull { it.value.length } ?: 0
        assertTrue(includedTextLength in 199_000 until StructuredDocumentTextImporter.DEFAULT_MAX_OUTPUT_CHARACTERS)
    }

    private fun docx(extraPath: String? = null, validContentTypes: Boolean = true, additionalText: String = ""): ByteArray {
        val contentType = if (validContentTypes) MAIN_CONTENT_TYPE else "application/zip"
        val contentTypes = """<?xml version="1.0"?><Types><Override PartName="/word/document.xml" ContentType="$contentType"/></Types>"""
        val document = """<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>First &amp; second</w:t></w:r><w:r><w:tab/></w:r><w:r><w:t>column</w:t></w:r></w:p><w:p><w:r><w:t>continued</w:t><w:br/><w:t>resumed</w:t></w:r></w:p><w:p><w:r><w:delText>deleted text</w:delText><w:t>Final paragraph</w:t></w:r></w:p><w:p><w:r><w:t>$additionalText</w:t></w:r></w:p></w:body></w:document>"""
        val files = mutableListOf(
            "[Content_Types].xml" to contentTypes,
            "word/document.xml" to document,
        )
        extraPath?.let { files += it to "unexpected" }
        return ZipWriter.write(files.map { (path, text) ->
            ZipWriter.FileSpec(path, text.encodeToByteArray(), ZipMethod.STORED)
        })
    }

    private companion object {
        const val MAIN_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
    }
}
