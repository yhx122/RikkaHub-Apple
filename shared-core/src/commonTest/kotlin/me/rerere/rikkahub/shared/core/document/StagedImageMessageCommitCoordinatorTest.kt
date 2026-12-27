package me.rerere.rikkahub.shared.core.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleCommitResult
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles

class StagedImageMessageCommitCoordinatorTest {
    @Test
    fun saveSuccessCommitsImagePayloadAndPersistsRewrittenPart() = runTest {
        val files = RecordingFiles()
        val attachment = attachment(files)
        var persisted: ChatPart.Image? = null
        val result = StagedImageMessageCommitCoordinator.commit(attachment) { persisted = it }
        assertEquals(ChatPart.Image("file:///app/image.png", "image/png"), persisted)
        assertEquals(1, files.commits)
        assertEquals(0, files.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.Committed, result)
    }

    @Test
    fun persistenceFailureRollsBackCommittedFilePayload() = runTest {
        val files = RecordingFiles()
        val result = StagedImageMessageCommitCoordinator.commit(attachment(files)) { error("save failed") }
        assertEquals(1, files.commits)
        assertEquals(1, files.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.PersistenceFailed(rollbackFailed = false), result)
    }

    @Test
    fun cancelledPersistenceRollsBackCommittedFilePayloadAndRethrows() = runTest {
        val files = RecordingFiles()
        var cancelled = false
        try {
            StagedImageMessageCommitCoordinator.commit(attachment(files)) {
                throw CancellationException("cancelled")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertEquals(true, cancelled)
        assertEquals(1, files.commits)
        assertEquals(1, files.rollbacks)
    }

    @Test
    fun attachmentCommitFailurePreventsMessagePersistence() = runTest {
        val files = RecordingFiles(failCommit = true)
        var persisted = false
        val result = StagedImageMessageCommitCoordinator.commit(attachment(files)) { persisted = true }
        assertEquals(false, persisted)
        assertEquals(1, files.commits)
        assertEquals(1, files.rollbacks)
        assertEquals(ConversationCapsuleCommitResult.AttachmentCommitFailed, result)
    }

    private fun attachment(files: RecordingFiles) = StagedImageAttachmentResult.Staged(
        part = ChatPart.Image("file:///app/image.png", "image/png"),
        files = files,
    )

    private class RecordingFiles(private val failCommit: Boolean = false) : ConversationCapsuleStagedFiles {
        override val replacementUris = mapOf("file:///source/image.png" to "file:///app/image.png")
        var commits = 0
        var rollbacks = 0
        override suspend fun commit() {
            commits++
            if (failCommit) error("commit failed")
        }
        override suspend fun rollback() { rollbacks++ }
    }
}
