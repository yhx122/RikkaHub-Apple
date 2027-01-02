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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationFolder
import me.rerere.rikkahub.ui.components.chat.ChatMessageScrollTarget
import me.rerere.rikkahub.ui.components.chat.ConversationHistorySection
import me.rerere.rikkahub.ui.components.chat.ConversationHistorySortOrder
import me.rerere.rikkahub.ui.components.chat.conversationHistoryPreview
import me.rerere.rikkahub.ui.components.chat.conversationHistorySections
import me.rerere.rikkahub.ui.components.chat.conversationPinSemantics
import me.rerere.rikkahub.ui.components.chat.messageSearchRoleLabel
import me.rerere.rikkahub.ui.components.chat.searchConversationMessages
import me.rerere.rikkahub.ui.components.chat.selectMatchingBranch
import me.rerere.rikkahub.ui.components.chat.scrollTarget
import kotlin.time.Clock

@Composable
fun ConversationHistoryList(
    conversations: List<ChatConversation>,
    selectedId: String,
    onSelect: (ChatConversation) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    initialQuery: String = "",
    enableMessageSearch: Boolean = false,
    onMessageSelect: ((ChatConversation, ChatMessageScrollTarget) -> Unit)? = null,
    onRename: ((ChatConversation) -> Unit)? = null,
    onDelete: ((ChatConversation) -> Unit)? = null,
    onPinnedChange: ((ChatConversation, Boolean) -> Unit)? = null,
    folders: List<ConversationFolder> = emptyList(),
    onMoveToFolder: ((ChatConversation, String?) -> Unit)? = null,
) {
    // The history surface can be opened by an external search shortcut. Keep the
    // field editable while also honoring a new query supplied by that caller.
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var messageSearch by remember { mutableStateOf(false) }
    var sortOrder by remember { mutableStateOf(ConversationHistorySortOrder.UPDATE_TIME) }
    var nextScrollRequestId by remember { mutableStateOf(0L) }
    var movingConversation by remember { mutableStateOf<ChatConversation?>(null) }
    val sections = remember(conversations, query, sortOrder) {
        conversationHistorySections(conversations, query, sortOrder = sortOrder)
    }
    val messageResults = remember(conversations, query, messageSearch) {
        if (messageSearch) searchConversationMessages(conversations, query) else emptyList()
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (enableMessageSearch) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = enabled, onClick = { messageSearch = false }) { Text("会话") }
                TextButton(enabled = enabled, onClick = { messageSearch = true }) { Text("搜索消息") }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = enabled,
            label = { Text(if (messageSearch) "搜索所有会话及消息分支" else "搜索会话标题或消息") },
        )
        if (!messageSearch) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("排序方式")
                TextButton(
                    enabled = enabled,
                    modifier = Modifier.semantics { selected = sortOrder == ConversationHistorySortOrder.UPDATE_TIME },
                    onClick = { sortOrder = ConversationHistorySortOrder.UPDATE_TIME },
                ) { Text("最近更新") }
                TextButton(
                    enabled = enabled,
                    modifier = Modifier.semantics { selected = sortOrder == ConversationHistorySortOrder.CREATE_TIME },
                    onClick = { sortOrder = ConversationHistorySortOrder.CREATE_TIME },
                ) { Text("创建时间") }
            }
        }
        if (messageSearch) {
            LazyColumn(modifier = Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (query.isBlank()) item { Text("输入关键字以搜索消息", modifier = Modifier.padding(12.dp)) }
                items(messageResults, key = { "${it.conversation.id}:${it.nodeId}:${it.alternativeIndex}:${it.message.id}" }) { result ->
                    val chatTitle = result.conversation.title.ifBlank { "新对话" }
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button) {
                            val selected = result.selectMatchingBranch(Clock.System.now().toEpochMilliseconds())
                            val target = result.scrollTarget(++nextScrollRequestId)
                            if (onMessageSelect == null) onSelect(selected) else onMessageSelect(selected, target)
                        },
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(chatTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${messageSearchRoleLabel(result.message.role)} · 分支 ${result.alternativeIndex + 1}/${result.conversation.nodes.firstOrNull { it.id == result.nodeId }?.alternatives?.size ?: 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(result.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (query.isNotBlank() && messageResults.isEmpty()) item { Text("没有匹配的消息", modifier = Modifier.padding(12.dp)) }
            }
        } else LazyColumn(modifier = Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                                val pinSemantics = conversationPinSemantics(title, conversation.pinned)
                                TextButton(
                                    enabled = enabled,
                                    modifier = Modifier.semantics {
                                        contentDescription = pinSemantics.action
                                        stateDescription = pinSemantics.state
                                    },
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
                            if (onMoveToFolder != null) {
                                TextButton(
                                    enabled = enabled,
                                    modifier = Modifier.semantics { contentDescription = "移动${title}到文件夹" },
                                    onClick = { movingConversation = conversation },
                                ) { Text("移动") }
                            }
                        }
                    }
                }
            }
            if (sections.isEmpty()) item { Text("没有匹配的会话", modifier = Modifier.padding(12.dp)) }
        }
    }
    movingConversation?.let { conversation ->
        val targetFolders = folders.filter { it.assistantId == conversation.assistantId }
        AlertDialog(
            onDismissRequest = { movingConversation = null },
            title = { Text("移动会话") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(
                        enabled = enabled,
                        onClick = {
                            onMoveToFolder?.invoke(conversation, null)
                            movingConversation = null
                        },
                    ) { Text("未归档") }
                    targetFolders.forEach { folder ->
                        TextButton(
                            enabled = enabled,
                            onClick = {
                                onMoveToFolder?.invoke(conversation, folder.id)
                                movingConversation = null
                            },
                        ) { Text(folder.name) }
                    }
                    if (targetFolders.isEmpty()) Text("该助手还没有文件夹。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { movingConversation = null }) { Text("取消") } },
        )
    }
}
