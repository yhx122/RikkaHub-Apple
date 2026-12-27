package me.rerere.rikkahub.shared.core.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleAttachment
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles

class StagedImageAttachmentTest {
    @Test
    fun sniffRecognizesSupportedPhotoHeaders() {
        assertEquals("image/png", StagedImageAttachment.sniffMediaType(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)))
        assertEquals("image/jpeg", StagedImageAttachment.sniffMediaType(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0x01)))
        assertEquals("image/gif", StagedImageAttachment.sniffMediaType("GIF89a".encodeToByteArray()))
        assertEquals("image/webp", StagedImageAttachment.sniffMediaType("RIFF1234WEBP".encodeToByteArray()))
        assertEquals("image/heic", StagedImageAttachment.sniffMediaType("0000ftypheic".encodeToByteArray()))
        assertEquals("image/heif", StagedImageAttachment.sniffMediaType("0000ftypmif1".encodeToByteArray()))
        assertEquals("image/avif", StagedImageAttachment.sniffMediaType("0000ftypavif".encodeToByteArray()))
    }

    @Test
    fun stagesValidImageWithStoreUriAndSniffedMimeType() = runTest {
        val sourceUrl = "file:///picker/photo.png"
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        var stored: List<ConversationCapsuleAttachment>? = null
        val result = StagedImageAttachment.stage(
            sourceUrl, "photo.png", "image/png", bytes, maxBytes = 1024,
            fileStore = ConversationCapsuleFileStore { attachments ->
                stored = attachments
                staged(mapOf(sourceUrl to "file:///app/capsule/image"))
            },
        )
        val staged = assertIs<StagedImageAttachmentResult.Staged>(result)
        assertEquals(ChatPart.Image("file:///app/capsule/image", "image/png"), staged.part)
        assertEquals(bytes.toList(), stored!!.single().bytes.toList())
        staged.files.commit()
    }

    @Test
    fun rejectsOversizeSpoofedMimeAndBadImageWithoutStaging() = runTest {
        var calls = 0
        val store = ConversationCapsuleFileStore { files ->
            calls++
            staged(mapOf(files.single().sourceUrl to "file:///app/image"))
        }
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        assertIs<StagedImageAttachmentResult.Rejected>(
            StagedImageAttachment.stage("file:///source/a.png", "a.png", "image/png", png, 4, store),
        )
        assertIs<StagedImageAttachmentResult.Rejected>(
            StagedImageAttachment.stage("file:///source/a.png", "a.png", "image/jpeg", png, 64, store),
        )
        assertIs<StagedImageAttachmentResult.Rejected>(
            StagedImageAttachment.stage("file:///source/a.png", "a.png", "image/png", byteArrayOf(1, 2), 64, store),
        )
        assertEquals(0, calls)
    }

    private fun staged(mapping: Map<String, String>) = object : ConversationCapsuleStagedFiles {
        override val replacementUris = mapping
        override suspend fun commit() = Unit
        override suspend fun rollback() = Unit
    }
}
