package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole

/** Returns the selected final user message ID when the selected conversation ends in a user/assistant pair. */
fun latestEditableUserMessageId(conversation: ChatConversation): String? {
    val messages = conversation.selectedMessages
    if (messages.size < 2) return null
    val lastIndex = messages.lastIndex
    if (messages[lastIndex].role != ChatRole.ASSISTANT || messages[lastIndex - 1].role != ChatRole.USER) return null
    return messages[lastIndex - 1].id
}

/** Replaces editable user text while retaining image, document, audio, and video parts in order. */
fun editedUserMessageParts(message: ChatMessage, editedText: String): List<ChatPart>? {
    if (message.role != ChatRole.USER) return null
    if (message.parts.any { it is ChatPart.Reasoning || it is ChatPart.Tool }) return null

    val attachmentParts = message.parts.filterNot { it is ChatPart.Text }
    if (editedText.isBlank() && attachmentParts.isEmpty()) return null

    val firstTextIndex = message.parts.indexOfFirst { it is ChatPart.Text }
    val replacement = editedText.takeIf(String::isNotBlank)?.let { ChatPart.Text(it) }
    val updated = buildList {
        message.parts.forEachIndexed { index, part ->
            when {
                part !is ChatPart.Text -> add(part)
                index == firstTextIndex && replacement != null -> add(replacement)
            }
        }
        if (firstTextIndex < 0 && replacement != null) add(0, replacement)
    }
    return updated.takeIf { it.isNotEmpty() }
}
