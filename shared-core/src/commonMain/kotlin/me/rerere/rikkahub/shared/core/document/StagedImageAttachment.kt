package me.rerere.rikkahub.shared.core.document

import kotlin.coroutines.cancellation.CancellationException
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleAttachment
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles

sealed interface StagedImageAttachmentResult {
    data class Staged(val part: ChatPart.Image, val files: ConversationCapsuleStagedFiles) : StagedImageAttachmentResult
    data class Rejected(val reason: Reason) : StagedImageAttachmentResult

    enum class Reason { INVALID_URI, INVALID_NAME, UNSUPPORTED_IMAGE, INVALID_IMAGE_BYTES, TOO_LARGE, STORAGE_FAILED, INVALID_URI_MAPPING }
}

/** Validates common raster/photo signatures and stages one image in platform-owned storage. */
object StagedImageAttachment {
    fun sniffMediaType(bytes: ByteArray): String? = when {
        bytes.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) -> "image/png"
        bytes.startsWith(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())) -> "image/jpeg"
        bytes.startsWithAscii("GIF87a") || bytes.startsWithAscii("GIF89a") -> "image/gif"
        bytes.size >= 12 && bytes.startsWithAscii("RIFF") && bytes.asciiAt(8, 4) == "WEBP" -> "image/webp"
        bytes.size >= 12 && bytes.asciiAt(4, 4) == "ftyp" -> when (bytes.asciiAt(8, 4)) {
            "heic", "heix", "hevc", "hevx" -> "image/heic"
            "mif1", "msf1" -> "image/heif"
            "avif", "avis" -> "image/avif"
            else -> null
        }
        else -> null
    }

    suspend fun stage(
        sourceUrl: String,
        fileName: String,
        declaredMediaType: String,
        bytes: ByteArray,
        maxBytes: Int,
        fileStore: ConversationCapsuleFileStore,
    ): StagedImageAttachmentResult {
        if (!sourceUrl.startsWith("file://") || sourceUrl.contains('\u0000')) {
            return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.INVALID_URI)
        }
        if (fileName.isBlank() || fileName.contains('\u0000')) {
            return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.INVALID_NAME)
        }
        if (maxBytes <= 0 || bytes.size > maxBytes) {
            return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.TOO_LARGE)
        }
        val mediaType = sniffMediaType(bytes)
            ?: return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.INVALID_IMAGE_BYTES)
        if (declaredMediaType.substringBefore(';').trim().lowercase() != mediaType) {
            return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.UNSUPPORTED_IMAGE)
        }

        val staged = try {
            fileStore.stageBatch(listOf(ConversationCapsuleAttachment(sourceUrl, fileName, mediaType, bytes)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.STORAGE_FAILED)
        }
        val destination = staged.replacementUris[sourceUrl]
        if (staged.replacementUris.keys != setOf(sourceUrl) || destination.isNullOrBlank() || destination == sourceUrl) {
            try {
                staged.rollback()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The store owns recovery if rollback itself fails.
            }
            return StagedImageAttachmentResult.Rejected(StagedImageAttachmentResult.Reason.INVALID_URI_MAPPING)
        }
        return StagedImageAttachmentResult.Staged(ChatPart.Image(destination, mediaType), staged)
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private fun ByteArray.startsWithAscii(prefix: String): Boolean = asciiAt(0, prefix.length) == prefix

    private fun ByteArray.asciiAt(offset: Int, length: Int): String? {
        if (offset < 0 || length < 0 || size < offset + length) return null
        return buildString(length) {
            for (index in offset until offset + length) append(this@asciiAt[index].toInt().toChar())
        }
    }
}
