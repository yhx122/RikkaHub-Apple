package me.rerere.rikkahub.shared.core.document

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.LocalDocumentResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedDocumentPayload
import me.rerere.rikkahub.shared.core.provider.resolveDocumentPrompt
import io.github.yuroyami.archivekodec.archive.zip.ZipMethod
import io.github.yuroyami.archivekodec.archive.zip.ZipWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EpubDocumentTextParserTest {
    @Test
    fun extractsSpineInReadingOrderAndDecodesTextWithoutReturningMarkup() {
        val result = StructuredDocumentTextImporter(mapOf(StructuredDocumentFormat.EPUB to EpubDocumentTextParser))
            .importDocument("book.epub", StructuredDocumentFormat.EPUB.mediaType, epub())

        val document = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("First & foremost\n\n# Second chapter", document.text)
        assertEquals(StructuredDocumentFormat.EPUB, document.format)
        assertTrue("<p>" !in document.text)
    }

    @Test
    fun rejectsUnsafeSpinePathsAndMalformedZip() {
        assertFails { EpubDocumentTextParser.extractText(epub(href = "%2e%2e/outside.xhtml")) }
        assertFails { EpubDocumentTextParser.extractText(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun importerAppliesExistingOutputLimitToExtractedEpubText() {
        val result = StructuredDocumentTextImporter(
            mapOf(StructuredDocumentFormat.EPUB to EpubDocumentTextParser),
            maxOutputCharacters = 12,
        ).importDocument("book.epub", StructuredDocumentFormat.EPUB.mediaType, epub())

        val parsed = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("First & fore", parsed.text)
        assertTrue(parsed.truncated)
    }

    @Test
    fun providerAttachmentPromptUsesExtractedEpubText() {
        val archive = epub()
        val prompt = resolveDocumentPrompt(
            ChatPart.Document("file:///private/book.epub", "book.epub", "application/epub+zip"),
            LocalDocumentResolver { uri, mediaType ->
                assertEquals("file:///private/book.epub", uri)
                assertEquals("application/epub+zip", mediaType)
                ResolvedDocumentPayload(archive, mediaType!!)
            },
        )

        assertTrue("First & foremost\n\n# Second chapter" in prompt)
        assertTrue("<script>" !in prompt)
        assertTrue("secret code" !in prompt)
    }

    @Test
    fun preservesOriginalHeadingEmphasisListsAndImageAltText() {
        val content = """<html><body><h1>Chapter</h1><p>A <strong>bold</strong> and <em>slanted</em> line.</p><ol><li>First</li><li>Second</li></ol><ul><li>Bullet</li></ul><img alt="Cover art"/><script>ignore this</script></body></html>"""

        val text = EpubDocumentTextParser.extractText(epub(firstChapter = content))

        assertTrue("# Chapter" in text)
        assertTrue("A **bold** and *slanted* line." in text)
        assertTrue("1. First\n2. Second" in text)
        assertTrue("- Bullet" in text)
        assertTrue("[image: Cover art]" in text)
        assertTrue("ignore this" !in text)
    }

    @Test
    fun decodesUtf8PercentEscapesInSpineHref() {
        val text = EpubDocumentTextParser.extractText(
            epub(
                href = "Text/%E7%AB%A0.xhtml",
                firstChapterPath = "OPS/Text/章.xhtml",
                firstChapter = "<html><body><p>章节正文</p></body></html>",
            ),
        )

        assertTrue("章节正文" in text)
    }

    private fun epub(
        href: String = "Text/one.xhtml",
        firstChapterPath: String = "OPS/Text/one.xhtml",
        firstChapter: String = "<html><body><p>First &amp; foremost</p><script>secret code</script></body></html>",
    ): ByteArray {
        val container = """<?xml version="1.0"?><container><rootfiles><rootfile full-path="OPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
        val packageXml = """<?xml version="1.0"?><package><manifest><item id="two" href="Text/two.xhtml" media-type="application/xhtml+xml"/><item id="one" href="$href" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>"""
        return ZipWriter.write(
            listOf(
                "META-INF/container.xml" to container,
                "OPS/book.opf" to packageXml,
                firstChapterPath to firstChapter,
                "OPS/Text/two.xhtml" to "<html><body><h1>Second chapter</h1></body></html>",
            ).map { (path, text) -> ZipWriter.FileSpec(path, text.encodeToByteArray(), ZipMethod.STORED) },
        )
    }
}
