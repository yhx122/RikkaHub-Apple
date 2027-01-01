package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ConversationLibraryTest {
    @Test
    fun messageNodeFavoriteRoundTripsDefaultsForLegacySnapshotsAndTogglesImmutably() {
        val original = MessageNode(
            "node",
            listOf(ChatMessage("message", ChatRole.ASSISTANT, listOf(ChatPart.Text("answer")), 1)),
        )
        val favorited = original.setFavorite(true)

        assertTrue(Json.decodeFromString<MessageNode>(Json.encodeToString(favorited)).isFavorite)
        assertFalse(Json.decodeFromString<MessageNode>(
            """{"id":"node","alternatives":[{"id":"message","role":"assistant","parts":[{"type":"text","text":"answer"}],"createdAtEpochMillis":1}],"selectedIndex":0}""",
        ).isFavorite)
        assertSame(favorited, favorited.setFavorite(true))
        assertFalse(favorited.toggleFavorite().isFavorite)
        assertFalse(original.isFavorite)
    }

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
    fun mergingNewerDraftKeepsMessageSnapshotWithoutChangingOtherConversations() {
        val first = chat("first").copy(draftText = "older draft")
        val second = chat("second").copy(draftText = "second draft")
        val base = ConversationLibrary(listOf(first, second), first.id)
        val latestDraft = base.update(first.copy(draftText = "new text typed during save"))
        val savedMessage = first.copy(
            title = "Updated title",
            nodes = listOf(MessageNode("node", listOf(
                ChatMessage("message", ChatRole.USER, listOf(ChatPart.Text("sent")), 2),
            ))),
        )
        val messageSnapshot = base.update(savedMessage)

        val merged = messageSnapshot.mergeLatestDraftFrom(latestDraft, first.id)

        assertEquals("new text typed during save", merged.conversations.first().draftText)
        assertEquals("Updated title", merged.conversations.first().title)
        assertEquals("sent", merged.conversations.first().selectedMessages.single().textContent())
        assertEquals("second draft", merged.conversations.last().draftText)
        assertEquals(first.id, merged.activeId)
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
    fun rejectsMessageIdsRepeatedAcrossDifferentHistoryNodes() {
        val repeatedMessage = ChatMessage("same-message", ChatRole.USER, listOf(ChatPart.Text("question")), 1)
        val conversation = chat("one").copy(
            nodes = listOf(
                MessageNode("first", listOf(repeatedMessage)),
                MessageNode("second", listOf(repeatedMessage.copy(createdAtEpochMillis = 2))),
            ),
        )

        assertFails { ConversationLibrary(listOf(conversation), "one") }
    }

    @Test
    fun forkAtMessageCopiesPrefixSelectsExactAlternativeAndDropsForkOnlyMetadata() {
        val attachmentParts = listOf(
            ChatPart.Text("question"),
            ChatPart.Image("file:///shared/image.png", "image/png"),
            ChatPart.Document("file:///shared/report.pdf", "report.pdf", "application/pdf"),
        )
        val rawPayload = AndroidConversationRawPayload(
            row = AndroidConversationRowPayload(
                id = "source", assistantId = "assistant", title = "Research", legacyNodesJson = "[]",
                createAtEpochMillis = 1, updateAtEpochMillis = 4, chatSuggestionsJson = "[]", isPinned = true,
                customSystemPrompt = "system", modeInjectionIdsJson = "[]", lorebookIdsJson = "[]",
                workspaceCwd = "", folderId = "", configJson = "{}", preview = "",
            ),
            nodes = emptyList(),
        )
        val config = ConversationConfig(providerId = "provider", modelId = "model", agentModeEnabled = true)
        val source = ChatConversation(
            id = "source",
            assistantId = "assistant",
            title = "Research",
            nodes = listOf(
                MessageNode("first", listOf(ChatMessage("u1", ChatRole.USER, listOf(ChatPart.Text("start")), 2))),
                MessageNode(
                    "target",
                    listOf(
                        ChatMessage("answer-a", ChatRole.ASSISTANT, listOf(ChatPart.Text("other branch")), 3),
                        ChatMessage("target-id", ChatRole.USER, attachmentParts, 4),
                    ),
                    selectedIndex = 0,
                ),
                MessageNode("after-target", listOf(ChatMessage("later", ChatRole.ASSISTANT, listOf(ChatPart.Text("later")), 5))),
            ),
            createdAtEpochMillis = 1,
            updatedAtEpochMillis = 5,
            pinned = true,
            config = config,
            systemPrompt = "System prompt",
            draftText = "unfinished draft",
            androidRawPayload = rawPayload,
        )
        val library = ConversationLibrary(listOf(source), source.id)

        val forkedLibrary = library.forkAtMessage(
            sourceConversationId = source.id,
            messageId = "target-id",
            newConversationId = "fork",
            nowEpochMillis = 99,
            newNodeId = { index -> "fork-node-$index" },
            newMessageId = { nodeIndex, alternativeIndex -> "fork-message-$nodeIndex-$alternativeIndex" },
        )
        val fork = forkedLibrary.active

        assertEquals("fork", forkedLibrary.activeId)
        assertEquals(listOf("fork-node-0", "fork-node-1"), fork.nodes.map { it.id })
        assertEquals(1, fork.nodes.last().selectedIndex)
        assertEquals("fork-message-1-1", fork.nodes.last().selected!!.id)
        assertEquals("question", fork.nodes.last().selected!!.textContent())
        assertEquals(attachmentParts, fork.nodes.last().selected!!.parts)
        assertEquals(config, fork.config)
        assertEquals("assistant", fork.assistantId)
        assertEquals("System prompt", fork.systemPrompt)
        assertEquals("Research(1)", fork.title)
        assertEquals(99, fork.createdAtEpochMillis)
        assertEquals(99, fork.updatedAtEpochMillis)
        assertEquals(false, fork.pinned)
        assertEquals("", fork.draftText)
        assertNull(fork.androidRawPayload)
        assertEquals("file:///shared/image.png", (fork.nodes.last().selected!!.parts[1] as ChatPart.Image).uri)
        assertEquals(3, library.active.nodes.size)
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
