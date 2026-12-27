package me.rerere.rikkahub.shared.core.document

import kotlin.coroutines.cancellation.CancellationException
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleAttachment
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles

sealed interface StagedTextDocumentAttachmentResult {
    data class Staged(
        val part: ChatPart.Document,
        val decodedText: String,
        val files: ConversationCapsuleStagedFiles,
    ) : StagedTextDocumentAttachmentResult

    data class Rejected(val reason: Reason) : StagedTextDocumentAttachmentResult

    enum class Reason { DOCUMENT_REJECTED, STORAGE_FAILED, INVALID_URI_MAPPING }
}

/** Stages exactly one validated document payload; callers commit or roll back around message persistence. */
object StagedTextDocumentAttachment {
    suspend fun stage(
        sourceUrl: String,
        fileName: String,
        mediaType: String,
        bytes: ByteArray,
        fileStore: ConversationCapsuleFileStore,
        maxBytes: Int = PlainTextDocumentImporter.DEFAULT_MAX_BYTES,
    ): StagedTextDocumentAttachmentResult {
        val validated = PlainTextDocumentAttachmentBuilder.build(
            uri = sourceUrl,
            fileName = fileName,
            mediaType = mediaType,
            bytes = bytes,
            maxBytes = maxBytes,
        )
        if (validated !is PlainTextDocumentAttachmentBuildResult.Built) {
            return StagedTextDocumentAttachmentResult.Rejected(
                StagedTextDocumentAttachmentResult.Reason.DOCUMENT_REJECTED,
            )
        }

        val staged = try {
            fileStore.stageBatch(
                listOf(ConversationCapsuleAttachment(sourceUrl, fileName, validated.part.mimeType, bytes)),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return StagedTextDocumentAttachmentResult.Rejected(StagedTextDocumentAttachmentResult.Reason.STORAGE_FAILED)
        }
        val destination = staged.replacementUris[sourceUrl]
        if (staged.replacementUris.keys != setOf(sourceUrl) || destination.isNullOrBlank() || destination == sourceUrl) {
            try {
                staged.rollback()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The storage implementation owns recovery if rollback itself fails.
            }
            return StagedTextDocumentAttachmentResult.Rejected(
                StagedTextDocumentAttachmentResult.Reason.INVALID_URI_MAPPING,
            )
        }
        return StagedTextDocumentAttachmentResult.Staged(
            part = validated.part.copy(uri = destination),
            decodedText = validated.decodedText,
            files = staged,
        )
    }
}
