package me.rerere.rikkahub.ui.components.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.memory.MemoryFile
import me.rerere.rikkahub.shared.core.memory.MemoryRepository
import me.rerere.rikkahub.shared.core.memory.MemoryWriteResult

/** User-facing, version-aware editor for the current assistant's Markdown memory files. */
@Composable
fun MemoryFilesPanel(
    repository: MemoryRepository,
    memoryId: String,
    modifier: Modifier = Modifier,
) {
    var files by remember(repository, memoryId) { mutableStateOf<List<MemoryFile>>(emptyList()) }
    var loading by remember(repository, memoryId) { mutableStateOf(true) }
    var status by remember(repository, memoryId) { mutableStateOf<String?>(null) }
    var editing by remember(repository, memoryId) { mutableStateOf<MemoryFile?>(null) }
    var createFile by remember(repository, memoryId) { mutableStateOf(false) }
    var deleteTarget by remember(repository, memoryId) { mutableStateOf<MemoryFile?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun reload() {
        loading = true
        try {
            files = repository.getFiles(memoryId)
            status = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "记忆文件读取失败；请稍后重试。"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(repository, memoryId) {
        reload()
        try {
            repository.getFilesFlow(memoryId).collect { files = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "记忆文件更新监听失败；可手动刷新。"
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = !loading, onClick = { createFile = true }) { Text("新建记忆文件") }
            TextButton(enabled = !loading, onClick = { scope.launch { reload() } }) { Text("刷新") }
        }
        if (loading) {
            Text("正在读取记忆文件…", style = MaterialTheme.typography.bodySmall)
        } else if (files.isEmpty()) {
            Text("尚无记忆文件。启用助手记忆后，聊天可以按需读取和更新这些 Markdown 文件。")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(files, key = MemoryFile::path) { file ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(file.title, style = MaterialTheme.typography.titleSmall)
                            Text(file.path, style = MaterialTheme.typography.labelSmall)
                            file.description.takeIf(String::isNotBlank)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                file.displayBody.lineSequence().firstOrNull(String::isNotBlank).orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                            )
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { editing = file }) { Text("编辑") }
                                TextButton(onClick = { deleteTarget = file }) { Text("删除") }
                            }
                        }
                    }
                }
            }
        }
        status?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }

    if (createFile || editing != null) {
        MemoryFileEditorDialog(
            initial = editing,
            onDismiss = { createFile = false; editing = null },
            onSave = { path, content, version ->
                when (val result = repository.writeFile(memoryId, path, content, version)) {
                    is MemoryWriteResult.Success -> {
                        status = "记忆文件已保存。"
                        createFile = false
                        editing = null
                        reload()
                        null
                    }
                    is MemoryWriteResult.Conflict -> if (result.current == null) {
                        "文件版本已变化或文件已删除；刷新列表后重试。"
                    } else {
                        "文件已在其他位置更新；重新打开最新版本再保存。"
                    }
                    is MemoryWriteResult.Rejected -> result.reason
                }
            },
        )
    }

    deleteTarget?.let { file ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除记忆文件？") },
            text = { Text("${file.title}\n${file.path}") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        when (val result = repository.deleteFile(memoryId, file.path, file.version)) {
                            is MemoryWriteResult.Success -> { status = "记忆文件已删除。"; reload() }
                            is MemoryWriteResult.Conflict -> status = "文件已变化；刷新后重试删除。"
                            is MemoryWriteResult.Rejected -> status = result.reason
                        }
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun MemoryFileEditorDialog(
    initial: MemoryFile?,
    onDismiss: () -> Unit,
    onSave: suspend (path: String, content: String, version: String) -> String?,
) {
    var path by remember(initial?.path) { mutableStateOf(initial?.path ?: "/topics/notes.md") }
    var content by remember(initial?.version) { mutableStateOf(initial?.content.orEmpty()) }
    var error by remember(initial?.version) { mutableStateOf<String?>(null) }
    var saving by remember(initial?.version) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建记忆文件" else "编辑记忆文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Markdown 路径") },
                    enabled = initial == null && !saving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Markdown 内容") },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                if (path.isBlank()) error = "请输入以 .md 结尾的路径。"
                else {
                    scope.launch {
                        saving = true
                        try {
                            error = onSave(path, content, initial?.version ?: MemoryRepository.NEW_FILE_VERSION)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "记忆文件保存失败；请检查设备存储后重试。"
                        } finally {
                            saving = false
                        }
                    }
                }
            }) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
