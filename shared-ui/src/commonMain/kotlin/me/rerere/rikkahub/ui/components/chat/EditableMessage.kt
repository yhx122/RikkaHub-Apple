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

/** Android exposes conversation-fork actions on user and assistant message rows. */
internal fun supportsMessageFork(message: ChatMessage): Boolean =
    message.role == ChatRole.USER || message.role == ChatRole.ASSISTANT

internal fun supportsMessageFavorite(message: ChatMessage): Boolean =
    message.role == ChatRole.USER || message.role == ChatRole.ASSISTANT

internal data class MessageForkActionModel(
    val label: String,
    val contentDescription: String,
    val stateDescription: String,
)

internal fun messageForkActionModel(enabled: Boolean): MessageForkActionModel = MessageForkActionModel(
    label = "从此处分叉",
    contentDescription = "从此消息创建新会话",
    stateDescription = if (enabled) "可用" else "当前不可用",
)

internal data class MessageFavoriteActionModel(
    val label: String,
    val contentDescription: String,
    val stateDescription: String,
)

internal fun messageFavoriteActionModel(isFavorite: Boolean): MessageFavoriteActionModel =
    if (isFavorite) {
        MessageFavoriteActionModel("取消收藏", "取消收藏消息", "消息已收藏")
    } else {
        MessageFavoriteActionModel("收藏", "收藏消息", "消息未收藏")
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
