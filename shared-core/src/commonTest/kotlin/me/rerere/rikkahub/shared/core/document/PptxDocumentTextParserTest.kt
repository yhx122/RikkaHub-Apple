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

class PptxDocumentTextParserTest {
    @Test
    fun extractsSlidesInPresentationOrderAndDecodesText() {
        val result = StructuredDocumentTextImporter(mapOf(StructuredDocumentFormat.PPTX to PptxDocumentTextParser))
            .importDocument("deck.pptx", StructuredDocumentFormat.PPTX.mediaType, pptx())

        val document = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("Second slide First & final slide", document.text)
        assertEquals(StructuredDocumentFormat.PPTX, document.format)
        assertTrue("<a:t>" !in document.text)
    }

    @Test
    fun rejectsUnsafeSlideTargetAndMalformedArchive() {
        assertFails { PptxDocumentTextParser.extractText(pptx(target = "../../../outside.xml")) }
        assertFails { PptxDocumentTextParser.extractText(byteArrayOf(0x50, 0x4b, 0x03)) }
    }

    @Test
    fun importerAppliesOutputLimitToExtractedPresentationText() {
        val result = StructuredDocumentTextImporter(
            mapOf(StructuredDocumentFormat.PPTX to PptxDocumentTextParser),
            maxOutputCharacters = 7,
        ).importDocument("deck.pptx", StructuredDocumentFormat.PPTX.mediaType, pptx())

        val document = assertIs<DocumentTextParseResult.Parsed>(result).document
        assertEquals("Second ", document.text)
        assertTrue(document.truncated)
    }

    @Test
    fun providerDocumentAttachmentUsesPresentationOrderText() {
        val archive = pptx()
        val prompt = resolveDocumentPrompt(
            ChatPart.Document("file:///private/deck.pptx", "deck.pptx", StructuredDocumentFormat.PPTX.mediaType),
            LocalDocumentResolver { _, mediaType -> ResolvedDocumentPayload(archive, mediaType!!) },
        )

        assertTrue("Second slide First & final slide" in prompt)
    }

    private fun pptx(target: String = "slides/slide2.xml"): ByteArray {
        val presentation = """<?xml version="1.0"?><p:presentation xmlns:p="p" xmlns:r="r"><p:sldIdLst><p:sldId id="2" r:id="rId2"/><p:sldId id="1" r:id="rId1"/></p:sldIdLst></p:presentation>"""
        val relationships = """<?xml version="1.0"?><Relationships><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="$target"/></Relationships>"""
        val files = listOf(
            "ppt/presentation.xml" to presentation,
            "ppt/_rels/presentation.xml.rels" to relationships,
            "ppt/slides/slide1.xml" to """<p:sld xmlns:a="a"><a:t>First &amp; final slide</a:t></p:sld>""",
            "ppt/slides/slide2.xml" to """<p:sld xmlns:a="a"><a:t>Second</a:t><a:t>slide</a:t></p:sld>""",
        )
        return ZipWriter.write(files.map { (path, content) ->
            ZipWriter.FileSpec(path, content.encodeToByteArray(), ZipMethod.STORED)
        })
    }
}
