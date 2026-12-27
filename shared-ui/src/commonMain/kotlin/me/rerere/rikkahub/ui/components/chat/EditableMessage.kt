package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatRole

/** Returns the selected final user message ID when the selected conversation ends in a user/assistant pair. */
fun latestEditableUserMessageId(conversation: ChatConversation): String? {
    val messages = conversation.selectedMessages
    if (messages.size < 2) return null
    val lastIndex = messages.lastIndex
    if (messages[lastIndex].role != ChatRole.ASSISTANT || messages[lastIndex - 1].role != ChatRole.USER) return null
    return messages[lastIndex - 1].id
}
