package me.rerere.rikkahub.shared.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConversationRepositoryTest {
    @Test
    fun savesAndLoadsTheWholeMessageTreeAndSelectedAlternative() {
        val snapshots = mutableMapOf<String, String>()
        val repository = ConversationRepository(object : ConversationSnapshotStore {
            override fun read(conversationId: String): String? = snapshots[conversationId]

            override fun write(conversationId: String, serializedConversation: String): Boolean {
                snapshots[conversationId] = serializedConversation
                return true
            }

            override fun delete(conversationId: String): Boolean = snapshots.remove(conversationId) != null
        })
        val conversation = ChatConversation(
            id = "conversation-1",
            assistantId = "assistant-1",
            nodes = listOf(
                MessageNode(
                    id = "node-1",
                    alternatives = listOf(
                        ChatMessage("old", ChatRole.ASSISTANT, listOf(ChatPart.Text("first")), 1),
                        ChatMessage("new", ChatRole.ASSISTANT, listOf(ChatPart.Text("second")), 2),
                    ),
                    selectedIndex = 1,
                )
            ),
            createdAtEpochMillis = 1,
        )

        assertTrue(repository.save(conversation))
        assertEquals(conversation, repository.load(conversation.id))
        assertEquals("second", repository.load(conversation.id)?.selectedMessages?.single()?.textContent())
    }
}
