package me.rerere.rikkahub.shared.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class MessageNodeOperationsTest {
    @Test
    fun lookupFindsMessagesInUnselectedBranches() {
        val node = MessageNode(
            id = "answer-node",
            alternatives = listOf(message("first"), message("second")),
            selectedIndex = 0,
        )
        val conversation = conversation(listOf(node))

        assertEquals(node, conversation.messageNodeContaining("second"))
        assertEquals(null, conversation.messageNodeContaining("missing"))
    }

    @Test
    fun updatingVisibleMessagesReplacesMatchingBranchWithoutChangingSelection() {
        val first = message("first", "original")
        val second = message("second", "alternate")
        val node = MessageNode("answer-node", listOf(first, second), selectedIndex = 1)
        val conversation = conversation(listOf(node))

        val updated = conversation.updateSelectedMessages(listOf(message("first", "revised")))

        assertEquals("revised", updated.nodes.single().alternatives[0].textContent())
        assertEquals(1, updated.nodes.single().selectedIndex)
        assertEquals("alternate", updated.selectedMessages.single().textContent())
    }

    @Test
    fun newMessageBecomesSelectedAlternativeAndTrailingNodesArePreserved() {
        val existing = MessageNode("answer-node", listOf(message("old")))
        val trailing = MessageNode("tail-node", listOf(message("tail")))
        val conversation = conversation(listOf(existing, trailing))

        val updated = conversation.updateSelectedMessages(listOf(message("new", "new answer")))

        assertEquals(listOf("old", "new"), updated.nodes[0].alternatives.map { it.id })
        assertEquals(1, updated.nodes[0].selectedIndex)
        assertEquals(trailing, updated.nodes[1])
        assertNotSame(conversation, updated)
    }

    @Test
    fun unchangedUpdateReturnsOriginalConversation() {
        val current = message("current", "same")
        val conversation = conversation(listOf(MessageNode("node", listOf(current))))

        val updated = conversation.updateSelectedMessages(listOf(current))

        assertSame(conversation, updated)
    }

    private fun message(id: String, text: String = id) = ChatMessage(
        id = id,
        role = ChatRole.ASSISTANT,
        parts = listOf(ChatPart.Text(text)),
        createdAtEpochMillis = 1,
    )

    private fun conversation(nodes: List<MessageNode>) = ChatConversation(
        id = "conversation",
        assistantId = "assistant",
        nodes = nodes,
        createdAtEpochMillis = 1,
    )
}
