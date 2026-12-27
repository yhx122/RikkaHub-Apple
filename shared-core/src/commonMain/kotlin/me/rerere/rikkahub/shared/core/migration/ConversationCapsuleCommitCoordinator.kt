package me.rerere.rikkahub.shared.core.migration

import kotlin.coroutines.cancellation.CancellationException

sealed interface ConversationCapsuleCommitResult {
    data object Committed : ConversationCapsuleCommitResult
    data class PersistenceFailed(val rollbackFailed: Boolean) : ConversationCapsuleCommitResult
    data object AttachmentCommitFailed : ConversationCapsuleCommitResult
}

/** Coordinates repository persistence with the attachment transaction returned by capsule import. */
object ConversationCapsuleCommitCoordinator {
    suspend fun commit(
        capsule: ImportedOriginalConversationCapsule,
        persist: suspend (ImportedOriginalConversation) -> Unit,
    ): ConversationCapsuleCommitResult {
        try {
            persist(capsule.conversation)
        } catch (cancelled: CancellationException) {
            rollback(capsule.stagedFiles)
            throw cancelled
        } catch (_: Exception) {
            return ConversationCapsuleCommitResult.PersistenceFailed(rollback(capsule.stagedFiles))
        }

        try {
            capsule.stagedFiles?.commit()
        } catch (cancelled: CancellationException) {
            rollback(capsule.stagedFiles)
            throw cancelled
        } catch (_: Exception) {
            rollback(capsule.stagedFiles)
            return ConversationCapsuleCommitResult.AttachmentCommitFailed
        }
        return ConversationCapsuleCommitResult.Committed
    }

    private suspend fun rollback(stagedFiles: ConversationCapsuleStagedFiles?): Boolean = try {
        stagedFiles?.rollback()
        false
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        true
    }
}
