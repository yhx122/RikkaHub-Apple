package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Platform-owned app-container storage for a complete serialized conversation snapshot. */
interface ConversationSnapshotStore {
    fun read(conversationId: String): String?
    fun write(conversationId: String, serializedConversation: String): Boolean
    fun delete(conversationId: String): Boolean
}

class ConversationRepository(
    private val store: ConversationSnapshotStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun load(conversationId: String): ChatConversation? = store.read(conversationId)?.let {
        json.decodeFromString<ChatConversation>(it)
    }

    fun save(conversation: ChatConversation): Boolean =
        store.write(conversation.id, json.encodeToString(conversation))

    fun delete(conversationId: String): Boolean = store.delete(conversationId)
}
