package me.rerere.rikkahub.shared.core.chat

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Finds the first node containing a message, including messages in unselected branches. */
fun ChatConversation.messageNodeContaining(messageId: String): MessageNode? =
    nodes.firstOrNull { node -> node.alternatives.any { it.id == messageId } }

/** Wraps a message in a new node, matching the upstream `UIMessage.toMessageNode()` helper. */
@OptIn(ExperimentalUuidApi::class)
fun ChatMessage.toMessageNode(): MessageNode = MessageNode(
    id = Uuid.random().toString(),
    alternatives = listOf(this),
)

/**
 * Updates the visible message sequence while preserving each node's existing alternatives.
 * A matching message id is replaced in place; a new id becomes the selected alternative. Nodes
 * beyond [messages] are retained, as in upstream `Conversation.updateCurrentMessages`.
 */
fun ChatConversation.updateSelectedMessages(messages: List<ChatMessage>): ChatConversation {
    val updatedNodes = nodes.toMutableList()
    messages.forEachIndexed { index, message ->
        val node = updatedNodes.getOrNull(index) ?: message.toMessageNode()
        val existingIndex = node.alternatives.indexOfFirst { it.id == message.id }
        val updatedNode = if (existingIndex >= 0) {
            node.copy(alternatives = node.alternatives.toMutableList().also { it[existingIndex] = message })
        } else {
            node.copy(alternatives = node.alternatives + message, selectedIndex = node.alternatives.size)
        }
        if (index == updatedNodes.size) updatedNodes.add(updatedNode) else updatedNodes[index] = updatedNode
    }
    return if (updatedNodes == nodes) this else copy(nodes = updatedNodes)
}
