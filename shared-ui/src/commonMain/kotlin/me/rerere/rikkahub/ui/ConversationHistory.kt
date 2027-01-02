package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import me.rerere.rikkahub.shared.core.chat.ConversationFolder
import me.rerere.rikkahub.ui.components.chat.ConversationFolderControls
import me.rerere.rikkahub.ui.components.chat.ChatMessageScrollTarget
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
    onMessageSelected: (ChatMessageScrollTarget) -> Unit,
) {
    var editing by remember { mutableStateOf<ChatConversation?>(null) }
    var deleting by remember { mutableStateOf<ChatConversation?>(null) }
    var title by remember { mutableStateOf("") }
    var selectedFolderId by remember(library.active.assistantId) { mutableStateOf<String?>(null) }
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
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ConversationFolderControls(
                                folders = library.folders,
                                assistantId = library.active.assistantId,
                                selectedFolderId = selectedFolderId,
                                enabled = !saving,
                                onSelect = { selectedFolderId = it },
                                onCreate = { name ->
                                    val folder = ConversationFolder(
                                        id = Uuid.random().toString(),
                                        assistantId = library.active.assistantId,
                                        name = name,
                                        sortIndex = library.folders.count { it.assistantId == library.active.assistantId },
                                        createdAt = Clock.System.now().toEpochMilliseconds(),
                                    )
                                    commit(library.createFolder(folder))
                                },
                                onRename = { id, name -> commit(library.renameFolder(id, name)) },
                                onDelete = { id ->
                                    commit(library.deleteFolder(id))
                                    if (selectedFolderId == id) selectedFolderId = null
                                },
                            )
                            ConversationHistoryList(
                                conversations = library.conversations.filter { selectedFolderId == null || it.folderId == selectedFolderId },
                                selectedId = library.activeId,
                                enabled = !saving,
                                enableMessageSearch = true,
                                folders = library.folders,
                                onMoveToFolder = { chat, folderId -> commit(library.moveToFolder(chat.id, folderId)) },
                                onMessageSelect = { chat, target ->
                                    commit(library.update(chat).select(chat.id))
                                    onMessageSelected(target)
                                    dismiss()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                onSelect = { chat ->
                                    val selected = library.update(chat).select(chat.id)
                                    commit(selected)
                                    dismiss()
                                },
                                onRename = { chat -> editing = chat; title = chat.title },
                                onDelete = { chat -> deleting = chat },
                                onPinnedChange = { chat, pinned -> commit(library.setPinned(chat.id, pinned)) },
                            )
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
