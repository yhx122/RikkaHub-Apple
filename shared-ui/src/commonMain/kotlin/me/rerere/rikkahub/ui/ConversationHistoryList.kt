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
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.ui.components.chat.ConversationHistorySection
import me.rerere.rikkahub.ui.components.chat.conversationHistoryPreview
import me.rerere.rikkahub.ui.components.chat.conversationHistorySections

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
