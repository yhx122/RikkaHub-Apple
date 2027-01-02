package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ConversationFolder

/** Folder filters and the small CRUD surface used by Apple conversation history. */
@Composable
fun ConversationFolderControls(
    folders: List<ConversationFolder>,
    assistantId: String,
    selectedFolderId: String?,
    enabled: Boolean,
    onSelect: (String?) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val assistantFolders = remember(folders, assistantId) {
        folders.filter { it.assistantId == assistantId }.sortedWith(compareBy<ConversationFolder> { it.sortIndex }.thenBy { it.name })
    }
    var managementOpen by remember { mutableStateOf(false) }
    var creatingFolder by remember { mutableStateOf(false) }
    var editingFolderId by remember { mutableStateOf<String?>(null) }
    var deletingFolderId by remember { mutableStateOf<String?>(null) }
    var folderName by remember { mutableStateOf("") }
    val editingFolder = assistantFolders.firstOrNull { it.id == editingFolderId }
    val deletingFolder = assistantFolders.firstOrNull { it.id == deletingFolderId }

    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = selectedFolderId == null,
            onClick = { if (enabled) onSelect(null) },
            enabled = enabled,
            label = { Text("全部") },
        )
        assistantFolders.forEach { folder ->
            FilterChip(
                selected = selectedFolderId == folder.id,
                onClick = { if (enabled) onSelect(folder.id) },
                enabled = enabled,
                label = { Text(folder.name, maxLines = 1) },
            )
        }
        TextButton(enabled = enabled, onClick = { managementOpen = true }) { Text("文件夹管理") }
    }

    if (managementOpen || creatingFolder || editingFolder != null || deletingFolder != null) {
        AlertDialog(
            onDismissRequest = {
                managementOpen = false
                creatingFolder = false
                editingFolderId = null
                deletingFolderId = null
            },
            title = {
                Text(when {
                    creatingFolder -> "新建文件夹"
                    editingFolder != null -> "重命名文件夹"
                    deletingFolder != null -> "删除文件夹？"
                    else -> "会话文件夹"
                })
            },
            text = {
                when {
                    creatingFolder -> OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it },
                        label = { Text("文件夹名称") },
                        singleLine = true,
                        enabled = enabled,
                    )
                    editingFolder != null -> OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it },
                        label = { Text("文件夹名称") },
                        singleLine = true,
                        enabled = enabled,
                    )
                    deletingFolder != null -> Text("删除“${deletingFolder.name}”后，其中的会话会保留并移到未归档。")
                    else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = enabled,
                            onClick = {
                                creatingFolder = true
                                folderName = ""
                                managementOpen = false
                            },
                        ) { Text("新建文件夹") }
                        if (assistantFolders.isEmpty()) {
                            Text("还没有文件夹", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        assistantFolders.forEach { folder ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(folder.name, modifier = Modifier.weight(1f), maxLines = 1)
                                TextButton(enabled = enabled, onClick = {
                                    folderName = folder.name
                                    editingFolderId = folder.id
                                }) { Text("改名") }
                                TextButton(enabled = enabled, onClick = { deletingFolderId = folder.id }) { Text("删除") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                when {
                    creatingFolder -> TextButton(
                        enabled = enabled && folderName.isNotBlank(),
                        onClick = {
                            onCreate(folderName.trim())
                            creatingFolder = false
                        },
                    ) { Text("创建") }
                    editingFolder != null -> TextButton(
                        enabled = enabled && folderName.isNotBlank(),
                        onClick = {
                            onRename(editingFolder.id, folderName.trim())
                            editingFolderId = null
                        },
                    ) { Text("保存") }
                    deletingFolder != null -> TextButton(
                        enabled = enabled,
                        onClick = {
                            onDelete(deletingFolder.id)
                            deletingFolderId = null
                        },
                    ) { Text("删除") }
                    else -> TextButton(enabled = enabled, onClick = { managementOpen = false }) { Text("完成") }
                }
            },
            dismissButton = {
                TextButton(enabled = enabled, onClick = {
                    if (creatingFolder || editingFolder != null || deletingFolder != null) {
                        creatingFolder = false
                        editingFolderId = null
                        deletingFolderId = null
                        managementOpen = true
                    } else {
                        managementOpen = false
                    }
                }) { Text("取消") }
            },
        )
    }
}
