package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.ui.components.richtext.markdownPreviewLine
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** Stable section data for the conversation history surface. */
data class ConversationHistorySection(val label: String, val conversations: List<ChatConversation>)

/** Sort date groups by their creation date or most recent activity, matching Android history. */
enum class ConversationHistorySortOrder { UPDATE_TIME, CREATE_TIME }

internal data class ConversationPinSemantics(val action: String, val state: String)

internal fun conversationPinSemantics(title: String, pinned: Boolean): ConversationPinSemantics =
    if (pinned) {
        ConversationPinSemantics("取消${title}置顶", "已置顶")
    } else {
        ConversationPinSemantics("置顶$title", "未置顶")
    }

/** A text match in one concrete message alternative, including an excerpt suitable for a result row. */
data class ConversationMessageSearchResult(
    val conversation: ChatConversation,
    val nodeId: String,
    val alternativeIndex: Int,
    val message: ChatMessage,
    val snippet: String,
)

/** One-shot request for the chat list to reveal a message selected from history search. */
data class ChatMessageScrollTarget(
    val conversationId: String,
    val nodeId: String,
    val messageId: String,
    val requestId: Long,
)

/** Resolve a target only in its owning conversation and only while its message still exists. */
fun ChatConversation.messageNodeIndex(target: ChatMessageScrollTarget): Int? {
    if (id != target.conversationId) return null
    val index = nodes.indexOfFirst { node ->
        node.id == target.nodeId && node.alternatives.any { it.id == target.messageId }
    }
    return index.takeIf { it >= 0 }
}

/** Searches every message part in every conversation and every branch alternative. */
fun searchConversationMessages(
    conversations: List<ChatConversation>,
    query: String,
    contextCharacters: Int = 72,
): List<ConversationMessageSearchResult> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return buildList {
        conversations.forEach { conversation ->
            conversation.nodes.forEach { node ->
                node.alternatives.forEachIndexed { alternativeIndex, message ->
                    message.parts.forEach { part ->
                        val searchableText = when (part) {
                            is ChatPart.Text -> part.text
                            // Tool output is shown in the transcript and is often the useful
                            // result users need to find later (search, shell, workspace, MCP).
                            is ChatPart.Tool -> listOfNotNull(part.name, part.inputJson, part.output)
                                .joinToString("\n")
                            is ChatPart.Document -> part.fileName
                            is ChatPart.Image -> attachmentSearchName(part.uri)
                            is ChatPart.Audio -> attachmentSearchName(part.uri)
                            is ChatPart.Video -> attachmentSearchName(part.uri)
                            else -> null
                        } ?: return@forEach
                        if (searchableText.contains(needle, ignoreCase = true)) {
                            add(ConversationMessageSearchResult(
                                conversation = conversation,
                                nodeId = node.id,
                                alternativeIndex = alternativeIndex,
                                message = message,
                                snippet = messageSearchSnippet(searchableText, needle, contextCharacters),
                            ))
                        }
                    }
                }
            }
        }
    }
}

/** Search only the user-facing file name; local attachment paths stay out of result snippets. */
private fun attachmentSearchName(uri: String): String? = uri
    .substringBefore('?')
    .substringBefore('#')
    .substringAfterLast('/')
    .substringAfterLast('\\')
    .takeIf(String::isNotBlank)

/** Returns the matching line context without changing the matched text or its case. */
fun messageSearchSnippet(text: String, query: String, contextCharacters: Int = 72): String {
    val needle = query.trim()
    if (needle.isEmpty()) return ""
    val matchStart = text.indexOf(needle, ignoreCase = true)
    if (matchStart < 0) return ""
    val start = (matchStart - contextCharacters.coerceAtLeast(0)).coerceAtLeast(0)
    val end = (matchStart + needle.length + contextCharacters.coerceAtLeast(0)).coerceAtMost(text.length)
    return buildString {
        if (start > 0) append("…")
        append(text.substring(start, end).replace('\n', ' '))
        if (end < text.length) append("…")
    }
}

/** Select the exact branch represented by a search hit before handing the conversation to UI state. */
fun ConversationMessageSearchResult.selectMatchingBranch(nowEpochMillis: Long): ChatConversation =
    conversation.selectBranch(nodeId, alternativeIndex, nowEpochMillis)

fun ConversationMessageSearchResult.scrollTarget(requestId: Long): ChatMessageScrollTarget =
    ChatMessageScrollTarget(conversation.id, nodeId, message.id, requestId)

fun messageSearchRoleLabel(role: ChatRole): String = when (role) {
    ChatRole.USER -> "用户"
    ChatRole.ASSISTANT -> "助手"
    ChatRole.SYSTEM -> "系统"
    ChatRole.TOOL -> "工具"
}

/** Pinned conversations come first; remaining conversations are grouped by the device's local date. */
fun conversationHistorySections(
    conversations: List<ChatConversation>,
    query: String = "",
    nowEpochMillis: Long = Clock.System.now().toEpochMilliseconds(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    sortOrder: ConversationHistorySortOrder = ConversationHistorySortOrder.UPDATE_TIME,
): List<ConversationHistorySection> {
    val normalizedQuery = query.trim()
    val filtered = conversations.filter { conversationHistoryMatches(it, normalizedQuery) }
    val timestamp: (ChatConversation) -> Long = when (sortOrder) {
        ConversationHistorySortOrder.UPDATE_TIME -> ChatConversation::updatedAtEpochMillis
        ConversationHistorySortOrder.CREATE_TIME -> ChatConversation::createdAtEpochMillis
    }
    val sections = mutableListOf<ConversationHistorySection>()
    val pinned = filtered.filter(ChatConversation::pinned).sortedByDescending(timestamp)
    if (pinned.isNotEmpty()) sections += ConversationHistorySection("置顶", pinned)

    val today = Instant.fromEpochMilliseconds(nowEpochMillis).toLocalDateTime(timeZone).date
    filtered.asSequence().filterNot(ChatConversation::pinned)
        .sortedByDescending(timestamp)
        .groupBy { conversation ->
            Instant.fromEpochMilliseconds(timestamp(conversation)).toLocalDateTime(timeZone).date
        }
        .forEach { (day, chats) -> sections += ConversationHistorySection(conversationDateLabel(day, today), chats) }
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

internal fun conversationDateLabel(date: LocalDate, today: LocalDate): String = when {
    date == today -> "今天"
    date == today.minus(DatePeriod(days = 1)) -> "昨天"
    date.year == today.year -> "${date.monthNumber}月${date.dayOfMonth}日"
    else -> "${date.year}年${date.monthNumber}月${date.dayOfMonth}日"
}
