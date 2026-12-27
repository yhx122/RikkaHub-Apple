package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.Serializable

/** The ordered set of conversations and the conversation currently shown by the chat UI. */
@Serializable
data class ConversationLibrary(
    val conversations: List<ChatConversation>,
    val activeId: String,
) {
    init {
        require(conversations.isNotEmpty()) { "A conversation library must contain a conversation" }
        require(conversations.map { it.id }.toSet().size == conversations.size) { "Conversation IDs must be unique" }
        require(activeId in conversations.map { it.id }) { "The active conversation must exist in the library" }
        conversations.forEach(::validateConversation)
    }

    val active: ChatConversation
        get() = conversations.single { it.id == activeId }

    fun update(chat: ChatConversation): ConversationLibrary {
        val index = conversations.indexOfFirst { it.id == chat.id }
        require(index >= 0) { "Conversation was not found" }
        return copy(conversations = conversations.toMutableList().also { it[index] = chat })
    }

    fun create(chat: ChatConversation): ConversationLibrary {
        require(conversations.none { it.id == chat.id }) { "Conversation already exists" }
        validateConversation(chat)
        return copy(conversations = conversations + chat, activeId = chat.id)
    }

    fun select(id: String): ConversationLibrary {
        require(conversations.any { it.id == id }) { "Conversation was not found" }
        return if (activeId == id) this else copy(activeId = id)
    }

    fun rename(id: String, title: String): ConversationLibrary {
        val chat = conversations.firstOrNull { it.id == id } ?: error("Conversation was not found")
        return update(chat.copy(title = title))
    }

    fun setPinned(id: String, pinned: Boolean): ConversationLibrary {
        val chat = conversations.firstOrNull { it.id == id } ?: error("Conversation was not found")
        return if (chat.pinned == pinned) this else update(chat.copy(pinned = pinned))
    }

    fun delete(id: String): ConversationLibrary {
        require(conversations.size > 1) { "The last conversation cannot be deleted" }
        val index = conversations.indexOfFirst { it.id == id }
        require(index >= 0) { "Conversation was not found" }
        val remaining = conversations.toMutableList().also { it.removeAt(index) }
        val nextActive = if (activeId == id) remaining.getOrNull(index)?.id ?: remaining.last().id else activeId
        return copy(conversations = remaining, activeId = nextActive)
    }

    companion object {
        private fun validateConversation(chat: ChatConversation) {
            require(chat.id.isNotBlank()) { "Conversation ID must not be blank" }
            require(chat.assistantId.isNotBlank()) { "Assistant ID must not be blank" }
            require(chat.nodes.all { it.id.isNotBlank() }) { "Message node IDs must not be blank" }
            require(chat.nodes.map { it.id }.toSet().size == chat.nodes.size) { "Message node IDs must be unique" }
            chat.nodes.forEach { node ->
                require(node.alternatives.isNotEmpty()) { "Message nodes must contain an alternative" }
                require(node.selectedIndex in node.alternatives.indices) { "Selected message branch is out of range" }
                require(node.alternatives.all { it.id.isNotBlank() }) { "Message IDs must not be blank" }
                require(node.alternatives.map { it.id }.toSet().size == node.alternatives.size) { "Message IDs must be unique within a node" }
            }
        }
    }
}
