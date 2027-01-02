package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import me.rerere.rikkahub.shared.core.chat.ConversationFolder
import me.rerere.rikkahub.shared.core.chat.ConversationLibraryRepository
import me.rerere.rikkahub.shared.core.chat.ConversationSnapshotStore
import me.rerere.rikkahub.shared.core.chat.MessageNode

class ConversationLibraryImportCoordinatorTest {
    @Test
    fun importsBatchKeepsIdConflictsSelectsLastNewAndRoundTripsLibrary() = runTest {
        val events = mutableListOf<String>()
        val current = ConversationLibrary(listOf(chat("collision", "Existing")), "collision")
            .createFolder(ConversationFolder("saved-folder", "assistant", "Saved", createdAt = 1))
        val firstImported = androidFixture("imported-a", "Imported A")
        val secondImported = androidFixture("imported-b", "Imported B")
        val prepared = listOf(
            PreparedConversationLibraryImport(chat("collision", "Conflict"), Files("conflict", events)),
            PreparedConversationLibraryImport(firstImported, Files("a", events)),
            PreparedConversationLibraryImport(chat("imported-a", "Duplicate in batch"), Files("duplicate", events)),
            PreparedConversationLibraryImport(secondImported, Files("b", events)),
        )
        var saved: ConversationLibrary? = null

        val result = ConversationLibraryImportCoordinator.importBatch(current, prepared) {
            saved = it
            true
        }

        val committed = assertIs<ConversationLibraryImportResult.Committed>(result).summary
        assertEquals(listOf("imported-a", "imported-b"), committed.importedIds)
        assertEquals(listOf("collision", "imported-a"), committed.skippedConflictingIds)
        assertEquals("imported-b", committed.library.activeId)
        assertEquals("Existing", committed.library.conversations.first().title)
        assertEquals(current.folders, committed.library.folders)
        assertEquals(
            listOf("rollback:duplicate", "rollback:conflict", "commit:a", "commit:b"),
            events,
        )

        val snapshot = mutableMapOf<String, String>()
        val repository = ConversationLibraryRepository(object : ConversationSnapshotStore {
            override fun read(conversationId: String): String? = snapshot[conversationId]
            override fun write(conversationId: String, serializedConversation: String): Boolean {
                snapshot[conversationId] = serializedConversation
                return true
            }
            override fun delete(conversationId: String): Boolean = snapshot.remove(conversationId) != null
        })
        assertTrue(repository.save(saved!!))
        assertEquals(committed.library, repository.load())
        assertEquals(firstImported, repository.load().conversations[1])
    }

    @Test
    fun failedPersistenceRollsBackEveryAcceptedAttachmentAfterCommit() = runTest {
        val events = mutableListOf<String>()
        val result = ConversationLibraryImportCoordinator.importBatch(
            ConversationLibrary(listOf(chat("existing", "Existing")), "existing"),
            listOf(
                PreparedConversationLibraryImport(chat("one", "One"), Files("one", events)),
                PreparedConversationLibraryImport(chat("two", "Two"), Files("two", events)),
            ),
        ) { false }

        val failure = assertIs<ConversationLibraryImportResult.PersistenceFailed>(result)
        assertFalse(failure.rollbackFailed)
        assertEquals(listOf("commit:one", "commit:two", "rollback:two", "rollback:one"), events)
    }

    @Test
    fun attachmentCommitFailureRollsBackTheWholeAcceptedBatch() = runTest {
        val events = mutableListOf<String>()
        val result = ConversationLibraryImportCoordinator.importBatch(
            ConversationLibrary(listOf(chat("existing", "Existing")), "existing"),
            listOf(
                PreparedConversationLibraryImport(chat("one", "One"), Files("one", events)),
                PreparedConversationLibraryImport(chat("two", "Two"), Files("two", events, failCommit = true)),
            ),
        ) { error("persistence must not run after attachment commit failure") }

        assertIs<ConversationLibraryImportResult.AttachmentCommitFailed>(result)
        assertEquals(listOf("commit:one", "commit:two", "rollback:two", "rollback:one"), events)
    }

    @Test
    fun noNewIdsOnlyRollsBackStagedFilesAndDoesNotPersist() = runTest {
        val events = mutableListOf<String>()
        var persistCalled = false
        val result = ConversationLibraryImportCoordinator.importBatch(
            ConversationLibrary(listOf(chat("one", "Existing")), "one"),
            listOf(PreparedConversationLibraryImport(chat("one", "Conflict"), Files("conflict", events))),
        ) {
            persistCalled = true
            true
        }

        val noChanges = assertIs<ConversationLibraryImportResult.NoChanges>(result)
        assertEquals(listOf("one"), noChanges.skippedConflictingIds)
        assertFalse(noChanges.cleanupFailed)
        assertFalse(persistCalled)
        assertEquals(listOf("rollback:conflict"), events)
    }

    @Test
    fun persistenceFailureReportsRollbackFailure() = runTest {
        val result = ConversationLibraryImportCoordinator.importBatch(
            ConversationLibrary(listOf(chat("existing", "Existing")), "existing"),
            listOf(PreparedConversationLibraryImport(chat("one", "One"), Files("one", mutableListOf(), failRollback = true))),
        ) { false }

        val failure = assertIs<ConversationLibraryImportResult.PersistenceFailed>(result)
        assertTrue(failure.rollbackFailed)
    }

    @Test
    fun cancellationDuringPersistenceStillRollsBackCommittedAttachments() = runTest {
        val events = mutableListOf<String>()
        val result = runCatching {
            ConversationLibraryImportCoordinator.importBatch(
                ConversationLibrary(listOf(chat("existing", "Existing")), "existing"),
                listOf(PreparedConversationLibraryImport(chat("one", "One"), SuspendingFiles("one", events))),
            ) {
                throw CancellationException("cancel import")
            }
        }.exceptionOrNull()

        assertIs<CancellationException>(result)
        assertEquals(listOf("commit:one", "rollback:one"), events)
    }

    private fun chat(id: String, title: String) =
        ChatConversation(id, "assistant", title, createdAtEpochMillis = 1, updatedAtEpochMillis = 2)

    /** Fields mirror a current Android conversation snapshot: branches, selected alternative and local media URLs. */
    private fun androidFixture(id: String, title: String) = chat(id, title).copy(
        nodes = listOf(
            MessageNode("node-$id", listOf(
                ChatMessage("alt-a-$id", ChatRole.USER, listOf(ChatPart.Text("old branch")), 3),
                ChatMessage("alt-b-$id", ChatRole.USER, listOf(
                    ChatPart.Text("current branch"),
                    ChatPart.Image("file:///private/$id.png", "image/png"),
                    ChatPart.Document("file:///private/$id.txt", "$id.txt", "text/plain"),
                ), 4),
            ), selectedIndex = 1),
        ),
        pinned = true,
    )

    private class Files(
        private val id: String,
        private val events: MutableList<String>,
        private val failCommit: Boolean = false,
        private val failRollback: Boolean = false,
    ) : ConversationCapsuleStagedFiles {
        override val replacementUris = emptyMap<String, String>()
        override suspend fun commit() {
            events += "commit:$id"
            if (failCommit) error("commit failed")
        }
        override suspend fun rollback() {
            events += "rollback:$id"
            if (failRollback) error("rollback failed")
        }
    }

    private class SuspendingFiles(
        private val id: String,
        private val events: MutableList<String>,
    ) : ConversationCapsuleStagedFiles {
        override val replacementUris = emptyMap<String, String>()
        override suspend fun commit() { events += "commit:$id" }
        override suspend fun rollback() {
            yield()
            events += "rollback:$id"
        }
    }
}
