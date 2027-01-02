package me.rerere.rikkahub.shared.core.migration

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

sealed interface ConversationCapsuleCommitResult {
    data object Committed : ConversationCapsuleCommitResult
    data class PersistenceFailed(val rollbackFailed: Boolean) : ConversationCapsuleCommitResult
    data object AttachmentCommitFailed : ConversationCapsuleCommitResult
}

/**
 * Commits attachments before persistence so a persisted URI is never intentionally published before
 * its file exists. Persistence failure or cancellation rolls back committed files. The stores cannot
 * share a transaction: process death between file commit and persistence can leave an orphan file,
 * which the platform store must reconcile separately.
 */
object ConversationCapsuleCommitCoordinator {
    suspend fun commit(
        capsule: ImportedOriginalConversationCapsule,
        persist: suspend (ImportedOriginalConversation) -> Unit,
    ): ConversationCapsuleCommitResult = commit(capsule.stagedFiles) { persist(capsule.conversation) }

    suspend fun commit(
        stagedFiles: ConversationCapsuleStagedFiles?,
        persist: suspend () -> Unit,
    ): ConversationCapsuleCommitResult {
        try {
            stagedFiles?.commit()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { rollback(stagedFiles) }
            throw cancelled
        } catch (_: Exception) {
            rollback(stagedFiles)
            return ConversationCapsuleCommitResult.AttachmentCommitFailed
        }

        try {
            persist()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { rollback(stagedFiles) }
            throw cancelled
        } catch (_: Exception) {
            return ConversationCapsuleCommitResult.PersistenceFailed(rollback(stagedFiles))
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
