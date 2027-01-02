package me.rerere.rikkahub.shared.core.migration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary

/** A converted conversation and the files staged while converting its capsule. */
data class PreparedConversationLibraryImport(
    val conversation: ChatConversation,
    val stagedFiles: ConversationCapsuleStagedFiles? = null,
)

data class ConversationLibraryImportSummary(
    val library: ConversationLibrary,
    val importedIds: List<String>,
    val skippedConflictingIds: List<String>,
)

sealed interface ConversationLibraryImportResult {
    data class Committed(val summary: ConversationLibraryImportSummary) : ConversationLibraryImportResult
    data class NoChanges(val skippedConflictingIds: List<String>, val cleanupFailed: Boolean) : ConversationLibraryImportResult
    data class InvalidInput(val cleanupFailed: Boolean) : ConversationLibraryImportResult
    data class AttachmentCommitFailed(val summary: ConversationLibraryImportSummary, val rollbackFailed: Boolean) : ConversationLibraryImportResult
    data class PersistenceFailed(val summary: ConversationLibraryImportSummary, val rollbackFailed: Boolean) : ConversationLibraryImportResult
}

/**
 * Merges a batch with deterministic keep-existing conflict handling. New IDs are appended in input
 * order; when requested, the last newly imported conversation becomes active. All accepted files
 * are committed before one library write, then rolled back if any commit or persistence fails.
 */
object ConversationLibraryImportCoordinator {
    suspend fun importBatch(
        current: ConversationLibrary,
        prepared: List<PreparedConversationLibraryImport>,
        activateLastImported: Boolean = true,
        persist: suspend (ConversationLibrary) -> Boolean,
    ): ConversationLibraryImportResult {
        val occupiedIds = current.conversations.mapTo(mutableSetOf()) { it.id }
        val accepted = mutableListOf<PreparedConversationLibraryImport>()
        val skipped = mutableListOf<PreparedConversationLibraryImport>()
        prepared.forEach { item ->
            if (item.conversation.id in occupiedIds) skipped += item
            else {
                occupiedIds += item.conversation.id
                accepted += item
            }
        }

        val skippedIds = skipped.map { it.conversation.id }
        if (accepted.isEmpty()) {
            return ConversationLibraryImportResult.NoChanges(
                skippedConflictingIds = skippedIds,
                cleanupFailed = rollbackAll(skipped.mapNotNull { it.stagedFiles }),
            )
        }

        val summary = try {
            val imported = accepted.map { it.conversation }
            val activeId = if (activateLastImported) imported.last().id else current.activeId
            ConversationLibraryImportSummary(
                library = ConversationLibrary(current.conversations + imported, activeId, current.folders),
                importedIds = imported.map { it.id },
                skippedConflictingIds = skippedIds,
            )
        } catch (_: Exception) {
            val cleanupFailed = rollbackAll(prepared.mapNotNull { it.stagedFiles })
            return ConversationLibraryImportResult.InvalidInput(cleanupFailed)
        }

        val acceptedFiles = accepted.mapNotNull { it.stagedFiles }
        val skippedCleanupFailed = rollbackAll(skipped.mapNotNull { it.stagedFiles })
        if (skippedCleanupFailed) {
            return ConversationLibraryImportResult.AttachmentCommitFailed(
                summary,
                rollbackFailed = rollbackAll(acceptedFiles),
            )
        }

        try {
            acceptedFiles.forEach { it.commit() }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { rollbackAll(acceptedFiles) }
            throw cancelled
        } catch (_: Exception) {
            return ConversationLibraryImportResult.AttachmentCommitFailed(
                summary,
                rollbackFailed = rollbackAll(acceptedFiles),
            )
        }

        val saved = try {
            persist(summary.library)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { rollbackAll(acceptedFiles) }
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!saved) {
            return ConversationLibraryImportResult.PersistenceFailed(
                summary,
                rollbackFailed = rollbackAll(acceptedFiles),
            )
        }
        return ConversationLibraryImportResult.Committed(summary)
    }

    private suspend fun rollbackAll(files: List<ConversationCapsuleStagedFiles>): Boolean {
        var failed = false
        files.asReversed().forEach { file ->
            try {
                file.rollback()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        return failed
    }
}
