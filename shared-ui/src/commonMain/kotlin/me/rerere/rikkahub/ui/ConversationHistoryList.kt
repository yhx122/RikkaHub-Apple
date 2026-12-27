package me.rerere.rikkahub.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.ui.components.richtext.markdownPreviewLine

/** Stable section data also used by common tests and non-Compose callers. */
data class ConversationHistorySection(val label: String, val conversations: List<ChatConversation>)

/** Pinned conversations come first; remaining conversations are newest-first and grouped by UTC date. */
fun conversationHistorySections(
    conversations: List<ChatConversation>,
    query: String = "",
): List<ConversationHistorySection> {
    val normalizedQuery = query.trim()
    val filtered = conversations.filter {
        conversationHistoryMatches(it, normalizedQuery)
    }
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

@Composable
fun ConversationHistoryList(
    conversations: List<ChatConversation>,
    selectedId: String,
    onSelect: (ChatConversation) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    initialQuery: String = "",
    onRename: ((ChatConversation) -> Unit)? = null,
    onDelete: ((ChatConversation) -> Unit)? = null,
    onPinnedChange: ((ChatConversation, Boolean) -> Unit)? = null,
) {
    var query by remember { mutableStateOf(initialQuery) }
    val sections = remember(conversations, query) { conversationHistorySections(conversations, query) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = enabled,
            label = { Text("搜索标题或消息") },
        )
        LazyColumn(modifier = Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            sections.forEach { section ->
                item(key = "section:${section.label}") {
                    Text(
                        section.label,
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(section.conversations, key = { it.id }) { conversation ->
                    val title = conversation.title.ifBlank { "新对话" }
                    val preview = conversationHistoryPreview(conversation)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .semantics {
                                    selected = conversation.id == selectedId
                                    contentDescription = "$title，${conversation.nodes.size} 条消息"
                                }
                                .clickable(enabled = enabled, role = Role.Button) { onSelect(conversation) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = title,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (conversation.id == selectedId) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                            Text("${conversation.nodes.size} 条消息", style = MaterialTheme.typography.labelSmall)
                        }
                        if (preview.isNotEmpty()) {
                            Text(
                                text = preview,
                                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            onPinnedChange?.let { changePinned ->
                                val action = if (conversation.pinned) "取消${title}置顶" else "置顶${title}"
                                TextButton(
                                    enabled = enabled,
                                    modifier = Modifier.semantics { contentDescription = action },
                                    onClick = { changePinned(conversation, !conversation.pinned) },
                                ) { Text(if (conversation.pinned) "取消置顶" else "置顶") }
                            }
                            onRename?.let { rename ->
                                TextButton(
                                    enabled = enabled,
                                    modifier = Modifier.semantics { contentDescription = "重命名$title" },
                                    onClick = { rename(conversation) },
                                ) { Text("改名") }
                            }
                            onDelete?.let { delete ->
                                TextButton(
                                    enabled = enabled,
                                    modifier = Modifier.semantics { contentDescription = "删除$title" },
                                    onClick = { delete(conversation) },
                                ) { Text("删除") }
                            }
                        }
                    }
                }
            }
            if (sections.isEmpty()) item { Text("没有匹配的会话", modifier = Modifier.padding(12.dp)) }
        }
    }
}

/** Last visible user/assistant text on the currently selected message branch. */
internal fun conversationHistoryPreview(conversation: ChatConversation): String =
    conversation.selectedMessages.asReversed().asSequence()
        .filter { it.role == ChatRole.USER || it.role == ChatRole.ASSISTANT }
        .map { message ->
            message.parts.filterIsInstance<ChatPart.Text>().joinToString(" ") { it.text }
        }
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
