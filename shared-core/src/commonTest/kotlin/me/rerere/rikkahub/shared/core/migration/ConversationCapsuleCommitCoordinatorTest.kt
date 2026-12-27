package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class ConversationCapsuleCommitCoordinatorTest {
    @Test
    fun noAttachmentsPersistsAndReturnsCommitted() = runTest {
        var persisted = false
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(null)) { persisted = true }
        assertEquals(true, persisted)
        assertEquals(ConversationCapsuleCommitResult.Committed, result)
    }

    @Test
    fun saveSuccessCommitsStagedFiles() = runTest {
        val staged = RecordingStagedFiles()
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(staged)) {}
        assertEquals(1, staged.commits)
        assertEquals(0, staged.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.Committed, result)
    }

    @Test
    fun saveFailureRollsBackAndReportsRollbackFailureSafely() = runTest {
        val staged = RecordingStagedFiles(failRollback = true)
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(staged)) { error("save failed") }
        assertEquals(0, staged.commits)
        assertEquals(1, staged.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.PersistenceFailed(rollbackFailed = true), result)
    }

    @Test
    fun attachmentCommitFailureAttemptsRollbackAndReportsSafeOutcome() = runTest {
        val staged = RecordingStagedFiles(failCommit = true)
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(staged)) {}
        assertEquals(1, staged.commits)
        assertEquals(1, staged.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.AttachmentCommitFailed, result)
    }

    @Test
    fun attachmentCommitAndRollbackFailureStillReturnsSafeOutcome() = runTest {
        val staged = RecordingStagedFiles(failCommit = true, failRollback = true)
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(staged)) {}
        assertEquals(1, staged.commits)
        assertEquals(1, staged.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.AttachmentCommitFailed, result)
    }

    private fun capsule(staged: ConversationCapsuleStagedFiles?) = ImportedOriginalConversationCapsule(
        conversation = ImportedOriginalConversation(
            id = "id", assistantId = "assistant", title = "title", legacyNodesJson = "[]",
            createAtEpochMillis = 1, updateAtEpochMillis = 2, chatSuggestionsJson = "[]", isPinned = false,
            customSystemPrompt = "", modeInjectionIdsJson = "[]", lorebookIdsJson = "[]", workspaceCwd = "",
            folderId = "", configJson = "", preview = "", nodes = emptyList(),
        ),
        replacementUris = emptyMap(),
        stagedFiles = staged,
    )

    private class RecordingStagedFiles(
        private val failCommit: Boolean = false,
        private val failRollback: Boolean = false,
    ) : ConversationCapsuleStagedFiles {
        override val replacementUris = emptyMap<String, String>()
        var commits = 0
        var rollbacks = 0
        override suspend fun commit() {
            commits++
            if (failCommit) error("commit failed")
        }
        override suspend fun rollback() {
            rollbacks++
            if (failRollback) error("rollback failed")
        }
    }
}
