package me.rerere.rikkahub.shared.core.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import me.rerere.rikkahub.shared.core.chat.ChatPart

class PlainTextDocumentAttachmentBuilderTest {
    @Test
    fun buildsDocumentPartWithValidatedMimeFilenameAndDecodedText() {
        val result = PlainTextDocumentAttachmentBuilder.build(
            uri = "file:///private/imported/notes.md",
            fileName = "notes.md",
            mediaType = "text/markdown; charset=utf-8",
            bytes = "# Notes".encodeToByteArray(),
        )
        val built = assertIs<PlainTextDocumentAttachmentBuildResult.Built>(result)
        assertEquals(ChatPart.Document("file:///private/imported/notes.md", "notes.md", "text/markdown"), built.part)
        assertEquals("# Notes", built.decodedText)
    }

    @Test
    fun preservesImporterSizeAndMediaTypeRejections() {
        val result = PlainTextDocumentAttachmentBuilder.build(
            uri = "file:///private/notes.txt",
            fileName = "notes.txt",
            mediaType = "text/plain",
            bytes = byteArrayOf(1, 2),
            maxBytes = 1,
        )
        assertIs<PlainTextDocumentAttachmentBuildResult.Rejected>(result)
        val unsupported = PlainTextDocumentAttachmentBuilder.build(
            uri = "file:///private/scan.pdf",
            fileName = "scan.pdf",
            mediaType = "application/pdf",
            bytes = byteArrayOf(1),
        )
        assertIs<PlainTextDocumentAttachmentBuildResult.Rejected>(unsupported)
    }

    @Test
    fun rejectsUrisOutsideAppFileStorage() {
        val result = PlainTextDocumentAttachmentBuilder.build(
            uri = "https://example.com/note.txt",
            fileName = "note.txt",
            mediaType = "text/plain",
            bytes = "note".encodeToByteArray(),
        )
        assertEquals(
            PlainTextDocumentAttachmentBuildResult.Reason.INVALID_URI,
            assertIs<PlainTextDocumentAttachmentBuildResult.Rejected>(result).reason,
        )
    }
}
