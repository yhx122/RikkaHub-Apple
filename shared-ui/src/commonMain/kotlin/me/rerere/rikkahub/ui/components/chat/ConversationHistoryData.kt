package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.ui.components.richtext.markdownPreviewLine

/** Stable section data for the conversation history surface. */
data class ConversationHistorySection(val label: String, val conversations: List<ChatConversation>)

/** Pinned conversations come first; remaining conversations are newest-first and grouped by UTC date. */
fun conversationHistorySections(
    conversations: List<ChatConversation>,
    query: String = "",
): List<ConversationHistorySection> {
    val normalizedQuery = query.trim()
    val filtered = conversations.filter { conversationHistoryMatches(it, normalizedQuery) }
    val sections = mutableListOf<ConversationHistorySection>()
    val pinned = filtered.filter(ChatConversation::pinned).sortedByDescending(ChatConversation::updatedAtEpochMillis)
    if (pinned.isNotEmpty()) sections += ConversationHistorySection("置顶", pinned)

    filtered.asSequence().filterNot(ChatConversation::pinned)
        .sortedByDescending(ChatConversation::updatedAtEpochMillis)
        .groupBy { epochDay(it.updatedAtEpochMillis) }
        .forEach { (day, chats) -> sections += ConversationHistorySection(formatUtcDay(day), chats) }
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

private fun epochDay(epochMillis: Long): Long = floorDiv(epochMillis, MILLIS_PER_DAY)

private fun formatUtcDay(epochDay: Long): String {
    val z = epochDay + 719468
    val era = floorDiv(z, 146097)
    val dayOfEra = z - era * 146097
    val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36524 - dayOfEra / 146096) / 365
    var year = yearOfEra + era * 400
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthPrime = (5 * dayOfYear + 2) / 153
    val day = dayOfYear - (153 * monthPrime + 2) / 5 + 1
    val month = monthPrime + if (monthPrime < 10) 3 else -9
    if (month <= 2) year++
    return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

private fun floorDiv(value: Long, divisor: Long): Long {
    val quotient = value / divisor
    return if (value % divisor < 0) quotient - 1 else quotient
}

private const val MILLIS_PER_DAY = 86_400_000L
