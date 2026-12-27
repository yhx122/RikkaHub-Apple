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
        assertEquals("image/heic", StagedImageAttachment.sniffMediaType(isoBmff("heic")))
        assertEquals("image/heif", StagedImageAttachment.sniffMediaType(isoBmff("mif1")))
        assertEquals("image/avif", StagedImageAttachment.sniffMediaType(isoBmff("avif")))
    }

    @Test
    fun sniffsCompatibleBrandsAndRejectsTruncatedOrMalformedIsoBmffHeaders() {
        assertEquals("image/avif", StagedImageAttachment.sniffMediaType(isoBmff("mif1", listOf("avif"))))
        assertEquals("image/heic", StagedImageAttachment.sniffMediaType(isoBmff("mif1", listOf("heic"))))
        assertEquals(null, StagedImageAttachment.sniffMediaType("0000ftypheic".encodeToByteArray()))
        assertEquals(null, StagedImageAttachment.sniffMediaType(isoBmff("avif").copyOf(15)))
        assertEquals(null, StagedImageAttachment.sniffMediaType(isoBmff("heic").copyOf().also { it[3] = 0x20 }))
    }

    @Test
    fun stagedIsoBmffImagesKeepDetectedHeifAndAvifMimeTypes() = runTest {
        for ((brand, expectedMime) in listOf("heic" to "image/heic", "mif1" to "image/heif", "avif" to "image/avif")) {
            val sourceUrl = "file:///picker/photo.$brand"
            var stored: ConversationCapsuleAttachment? = null
            val result = StagedImageAttachment.stage(
                sourceUrl,
                "photo.$brand",
                expectedMime,
                isoBmff(brand),
                maxBytes = 1024,
                fileStore = ConversationCapsuleFileStore { attachments ->
                    stored = attachments.single()
                    staged(mapOf(sourceUrl to "file:///app/capsule/$brand"))
                },
            )
            val staged = assertIs<StagedImageAttachmentResult.Staged>(result)
            assertEquals(expectedMime, staged.part.mimeType)
            assertEquals(expectedMime, stored?.mimeType)
            staged.files.commit()
        }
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

    private fun isoBmff(majorBrand: String, compatibleBrands: List<String> = emptyList()): ByteArray {
        val boxSize = 16 + compatibleBrands.size * 4
        val bytes = ByteArray(boxSize)
        bytes[0] = (boxSize shr 24).toByte()
        bytes[1] = (boxSize shr 16).toByte()
        bytes[2] = (boxSize shr 8).toByte()
        bytes[3] = boxSize.toByte()
        "ftyp".encodeToByteArray().copyInto(bytes, 4)
        majorBrand.encodeToByteArray().copyInto(bytes, 8)
        compatibleBrands.forEachIndexed { index, brand -> brand.encodeToByteArray().copyInto(bytes, 16 + index * 4) }
        return bytes
    }
}
