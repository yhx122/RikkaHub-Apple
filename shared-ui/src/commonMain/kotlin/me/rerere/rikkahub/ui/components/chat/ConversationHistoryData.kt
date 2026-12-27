package me.rerere.rikkahub.ui.components.chat

import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.ui.components.richtext.markdownPreviewLine

/** Stable section data for the conversation history surface. */
data class ConversationHistorySection(val label: String, val conversations: List<ChatConversation>)

/** Pinned conversations come first; remaining conversations are newest-first and grouped by local date. */
fun conversationHistorySections(
    conversations: List<ChatConversation>,
    query: String = "",
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): List<ConversationHistorySection> {
    val normalizedQuery = query.trim()
    val filtered = conversations.filter { conversationHistoryMatches(it, normalizedQuery) }
    val sections = mutableListOf<ConversationHistorySection>()
    val pinned = filtered.filter(ChatConversation::pinned).sortedByDescending(ChatConversation::updatedAtEpochMillis)
    if (pinned.isNotEmpty()) sections += ConversationHistorySection("置顶", pinned)

    filtered.asSequence().filterNot(ChatConversation::pinned)
        .sortedByDescending(ChatConversation::updatedAtEpochMillis)
        .groupBy { conversation ->
            Instant.fromEpochMilliseconds(conversation.updatedAtEpochMillis).toLocalDateTime(timeZone).date.toString()
        }
        .forEach { (day, chats) -> sections += ConversationHistorySection(day, chats) }
    return sections
}

/** Search title and readable text from every message alternative, including unselected branches. */
internal fun conversationHistoryMatches(conversation: ChatConversation, query: String): Boolean {
    if (query.isEmpty() || conversation.title.contains(query, ignoreCase = true)) return true
    return conversation.nodes.any { node ->
        node.alternatives.any { message ->
            message.parts.any { part -> part is ChatPart.Text && part.text.contains(query, ignoreCase = true) }
        }
    }
}

/** Last visible user/assistant text on the currently selected message branch. */
internal fun conversationHistoryPreview(conversation: ChatConversation): String =
    conversation.selectedMessages.asReversed().asSequence()
        .filter { it.role == ChatRole.USER || it.role == ChatRole.ASSISTANT }
        .map { message -> message.parts.filterIsInstance<ChatPart.Text>().joinToString(" ") { it.text } }
        .map { markdownPreviewLine(it) }
        .firstOrNull(String::isNotEmpty)
        .orEmpty()
