package me.rerere.rikkahub.shared.core.migration

/** Joins Room conversation and message-node rows using UUID identity semantics. */
object AndroidFullBackupRoomRowsMapper {
    /** Returns null when IDs are ambiguous or a node references a missing conversation. */
    fun map(
        conversations: List<OriginalConversationEntityRow>,
        messageNodes: List<OriginalMessageNodeRow>,
    ): List<AndroidFullBackupConversationRows>? {
        val conversationsById = conversations.associateBy { it.id.lowercase() }
        if (conversationsById.size != conversations.size) return null

        val nodesByConversation = messageNodes.groupBy { it.conversationId.lowercase() }
        if (nodesByConversation.keys.any { it !in conversationsById }) return null

        return conversations.map { conversation ->
            AndroidFullBackupConversationRows(
                conversation = conversation,
                messageNodes = nodesByConversation[conversation.id.lowercase()].orEmpty(),
            )
        }
    }
}
