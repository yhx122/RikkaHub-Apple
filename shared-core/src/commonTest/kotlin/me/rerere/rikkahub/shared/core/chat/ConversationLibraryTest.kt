package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationLibraryTest {
    @Test
    fun persistsMultipleConversationsWithBranchesAndAttachmentUris() {
        val store = MemorySnapshotStore()
        val repository = ConversationLibraryRepository(store)
        val first = chat("first").copy(nodes = listOf(
            MessageNode("node", listOf(
                ChatMessage("a", ChatRole.ASSISTANT, listOf(ChatPart.Text("old")), 2),
                ChatMessage("b", ChatRole.ASSISTANT, listOf(ChatPart.Text("chosen")), 3),
            ), selectedIndex = 1),
            MessageNode("attachments", listOf(ChatMessage("user", ChatRole.USER, listOf(
                ChatPart.Image("file:///private/image.png", "image/png"),
                ChatPart.Document("file:///private/report.pdf", "report.pdf", "application/pdf"),
            ), 4)))
        ))
        val library = ConversationLibrary(listOf(first), first.id).create(chat("second"))

        assertTrue(repository.save(library))
        val loaded = repository.load()
        assertEquals(library, loaded)
        assertEquals("second", loaded.active.id)
        assertEquals("chosen", loaded.conversations.first().selectedMessages.first().textContent())
        assertEquals("file:///private/report.pdf", (loaded.conversations.first().nodes[1].selected!!.parts[1] as ChatPart.Document).uri)
    }

    @Test
    fun persistsDraftPerConversationAndOlderSnapshotsDefaultToEmptyDraft() {
        val first = chat("first").copy(draftText = "keep this draft")
        val second = chat("second").copy(draftText = "other conversation")
        val repository = ConversationLibraryRepository(MemorySnapshotStore())
        val library = ConversationLibrary(listOf(first, second), first.id)
        assertTrue(repository.save(library))
        assertEquals(library, repository.load())
        assertEquals("other conversation", repository.load().conversations.last().draftText)

        val legacyJson = """{"id":"primary","assistantId":"assistant","createdAtEpochMillis":1}"""
        val legacyStore = MemorySnapshotStore(mapOf("primary" to legacyJson))
        assertEquals("", ConversationLibraryRepository(legacyStore).load().active.draftText)
    }

    @Test
    fun firstLoadRecoversLegacyPrimaryAndKeepsItAsBackup() {
        val legacy = chat("primary").copy(title = "Recovered")
        val serialized = Json.encodeToString(legacy)
        val store = MemorySnapshotStore(mapOf("primary" to serialized))
        val loaded = ConversationLibraryRepository(store).load()

        assertEquals(legacy, loaded.active)
        assertEquals(serialized, store.read("primary"))
        assertEquals(loaded, ConversationLibraryRepository(store).load())
    }

    @Test
    fun corruptSnapshotsThrowAndInvalidLibrariesAreRejected() {
        val corruptLibrary = MemorySnapshotStore(mapOf(ConversationLibraryRepository.LIBRARY_KEY to "{broken"))
        assertFails { ConversationLibraryRepository(corruptLibrary).load() }

        val corruptLegacy = MemorySnapshotStore(mapOf("primary" to "{broken"))
        assertFails { ConversationLibraryRepository(corruptLegacy).load() }

        assertFails { ConversationLibrary(listOf(chat("same"), chat("same")), "same") }
        assertFails { ConversationLibrary(listOf(chat("one")), "missing") }
        assertFails {
            ConversationLibrary(listOf(chat("one").copy(nodes = listOf(MessageNode("empty", emptyList())))), "one")
        }
    }

    @Test
    fun immutableOperationsKeepActiveSelectionValidAndPreventDeletingLastChat() {
        val library = ConversationLibrary(listOf(chat("one")), "one")
            .create(chat("two"))
            .rename("one", "Renamed")
            .select("one")
        assertEquals("Renamed", library.active.title)
        val deleted = library.delete("one")
        assertEquals("two", deleted.activeId)
        assertFails { deleted.delete("two") }
        assertNull(library.conversations.first().nodes.firstOrNull())
    }

    @Test
    fun setPinnedChangesOnlyTheRequestedConversationAndIsIdempotent() {
        val library = ConversationLibrary(listOf(chat("one"), chat("two")), "one")

        val pinned = library.setPinned("two", true)

        assertFalse(library.conversations.last().pinned)
        assertTrue(pinned.conversations.last().pinned)
        assertFalse(pinned.conversations.first().pinned)
        assertEquals("one", pinned.activeId)
        assertTrue(pinned.setPinned("two", true) === pinned)
        assertFails { pinned.setPinned("missing", true) }
    }

    @Test
    fun failedWritesReportFailureAndDoNotReplaceSavedLibrary() {
        val store = MemorySnapshotStore(failWrites = true)
        val repository = ConversationLibraryRepository(store)
        assertFalse(repository.save(ConversationLibrary(listOf(chat("one")), "one")))
        assertNull(store.read(ConversationLibraryRepository.LIBRARY_KEY))
    }

    private fun chat(id: String) = ChatConversation(id, "assistant", createdAtEpochMillis = 1)

    private class MemorySnapshotStore(
        snapshots: Map<String, String> = emptyMap(),
        private val failWrites: Boolean = false,
    ) : ConversationSnapshotStore {
        private val snapshots = snapshots.toMutableMap()
        override fun read(conversationId: String): String? = snapshots[conversationId]
        override fun write(conversationId: String, serializedConversation: String): Boolean {
            if (failWrites) return false
            snapshots[conversationId] = serializedConversation
            return true
        }
        override fun delete(conversationId: String): Boolean = snapshots.remove(conversationId) != null
    }
}
