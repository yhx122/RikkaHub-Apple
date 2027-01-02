package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.test.runTest

class ConversationCapsuleCommitCoordinatorTest {
    @Test
    fun noAttachmentsPersistsAndReturnsCommitted() = runTest {
        val events = mutableListOf<String>()
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(null)) { events += "persist" }
        assertEquals(listOf("persist"), events)
        assertEquals(ConversationCapsuleCommitResult.Committed, result)
    }

    @Test
    fun commitsAttachmentsBeforePersistingReferences() = runTest {
        val events = mutableListOf<String>()
        val staged = RecordingStagedFiles(events)
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(staged)) { events += "persist" }
        assertEquals(listOf("commit", "persist"), events)
        assertEquals(1, staged.commits)
        assertEquals(0, staged.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.Committed, result)
    }

    @Test
    fun saveFailureRollsBackAndReportsRollbackFailureSafely() = runTest {
        val staged = RecordingStagedFiles(failRollback = true)
        val result = ConversationCapsuleCommitCoordinator.commit(capsule(staged)) { error("save failed") }
        assertEquals(1, staged.commits)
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

    @Test
    fun cancellationDuringPersistenceFinishesSuspendingAttachmentRollback() = runTest {
        var rollbackFinished = false
        val staged = object : ConversationCapsuleStagedFiles {
            override val replacementUris = emptyMap<String, String>()
            override suspend fun commit() = Unit
            override suspend fun rollback() {
                delay(1)
                rollbackFinished = true
            }
        }
        val commit = launch(start = CoroutineStart.UNDISPATCHED) {
            ConversationCapsuleCommitCoordinator.commit(capsule(staged)) { awaitCancellation() }
        }

        commit.cancelAndJoin()

        assertEquals(true, rollbackFinished)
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
        private val events: MutableList<String> = mutableListOf(),
        private val failCommit: Boolean = false,
        private val failRollback: Boolean = false,
    ) : ConversationCapsuleStagedFiles {
        override val replacementUris = emptyMap<String, String>()
        var commits = 0
        var rollbacks = 0
        override suspend fun commit() {
            commits++
            events += "commit"
            if (failCommit) error("commit failed")
        }
        override suspend fun rollback() {
            rollbacks++
            events += "rollback"
            if (failRollback) error("rollback failed")
        }
    }
}
