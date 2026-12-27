package me.rerere.rikkahub.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
@Composable
internal fun ConversationHistory(
    library: ConversationLibrary,
    saving: Boolean,
    failed: Boolean,
    dismiss: () -> Unit,
    commit: (ConversationLibrary) -> Unit,
) {
    var editing by remember { mutableStateOf<ChatConversation?>(null) }
    var deleting by remember { mutableStateOf<ChatConversation?>(null) }
    var title by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val edit = editing
    val remove = deleting
    fun back() {
        if (saving) return
        if (editing != null || deleting != null) {
            editing = null
            deleting = null
        } else dismiss()
    }
    fun fresh() = ChatConversation(
        id = Uuid.random().toString(),
        assistantId = library.active.assistantId,
        createdAtEpochMillis = Clock.System.now().toEpochMilliseconds(),
        config = library.active.config,
    )
    AlertDialog(
        onDismissRequest = { back() },
        title = { Text(when {
            edit != null -> "重命名会话"
            remove != null -> "删除会话？"
            else -> "会话记录"
        }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    edit != null -> OutlinedTextField(title, { title = it }, singleLine = true,
                        label = { Text("会话名称") }, enabled = !saving)
                    remove != null -> Text("将删除「${remove.title.ifBlank { "新对话" }}」及全部消息分支。此操作无法撤销。")
                    else -> {
                        OutlinedTextField(query, { query = it }, singleLine = true,
                            label = { Text("搜索会话标题") }, modifier = Modifier.fillMaxWidth())
                        val chats = remember(library, query) {
                            library.conversations.filter { it.title.contains(query.trim(), ignoreCase = true) }
                                .sortedByDescending { it.updatedAtEpochMillis }
                        }
                        LazyColumn(Modifier.heightIn(max = 380.dp)) {
                            items(chats, key = { it.id }) { chat ->
                                Row(Modifier.fillMaxWidth().clickable(enabled = !saving) {
                                    if (chat.id == library.activeId) dismiss() else commit(library.select(chat.id))
                                }, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                                        Text(chat.title.ifBlank { "新对话" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text((if (chat.id == library.activeId) "当前 · " else "") + "${chat.nodes.size} 条消息",
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    TextButton(enabled = !saving, onClick = { editing = chat; title = chat.title }) { Text("改名") }
                                    TextButton(enabled = !saving, onClick = { deleting = chat }) { Text("删除") }
                                }
                            }
                            if (chats.isEmpty()) item { Text("没有匹配的会话") }
                        }
                    }
                }
                if (failed) Text("保存失败，当前会话仍保留。请检查存储空间后重试。", color = MaterialTheme.colorScheme.error)
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = { back() }) { Text("取消") } },
        confirmButton = {
            Button(enabled = !saving && (edit == null || title.isNotBlank()), onClick = {
                when {
                    edit != null -> commit(library.rename(edit.id, title.trim()))
                    remove != null -> {
                        val base = if (library.conversations.size == 1) library.create(fresh()) else library
                        commit(base.delete(remove.id))
                    }
                    else -> commit(library.create(fresh()))
                }
            }) { Text(if (edit != null) "保存" else if (remove != null) "确认删除" else "新建会话") }
        },
    )
}
