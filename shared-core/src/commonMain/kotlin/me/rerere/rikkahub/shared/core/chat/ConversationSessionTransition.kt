package me.rerere.rikkahub.shared.core.chat

/**
 * Captures the outgoing session before another conversation becomes active. Session snapshots can
 * be waiting behind a storage write when history selection is committed; after selection, the old
 * session observer intentionally stops writing. Preserve its latest message tree here while keeping
 * the library-owned draft for the outgoing conversation.
 */
fun ConversationLibrary.mergeOutgoingSessionBeforeSwitch(
    previousActiveId: String,
    sessionSnapshot: ChatConversation,
): ConversationLibrary {
    if (previousActiveId == activeId || sessionSnapshot.id != previousActiveId) return this
    val stored = conversations.firstOrNull { it.id == previousActiveId } ?: return this
    return update(sessionSnapshot.copy(draftText = stored.draftText))
}
