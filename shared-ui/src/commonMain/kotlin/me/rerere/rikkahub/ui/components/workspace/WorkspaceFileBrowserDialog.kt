package me.rerere.rikkahub.ui.components.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileEntry
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileStore
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileTools
import me.rerere.rikkahub.shared.core.workspace.WorkspaceSearchResult

/** Browses the active private workspace and edits bounded UTF-8 text files. */
@Composable
fun WorkspaceFileBrowserDialog(
    store: WorkspaceFileStore,
    onDismiss: () -> Unit,
) {
    var directory by remember(store) { mutableStateOf("") }
    var reloadRevision by remember(store) { mutableStateOf(0) }
    var entries by remember(store) { mutableStateOf<List<WorkspaceFileEntry>?>(null) }
    var listing by remember(store) { mutableStateOf(true) }
    var listError by remember(store) { mutableStateOf<String?>(null) }
    var selectedPath by remember(store) { mutableStateOf<String?>(null) }
    var loadedPath by remember(store) { mutableStateOf<String?>(null) }
    var draft by remember(store) { mutableStateOf("") }
    var originalContent by remember(store) { mutableStateOf<String?>(null) }
    var reading by remember(store) { mutableStateOf(false) }
    var readError by remember(store) { mutableStateOf<String?>(null) }
    var fileTooLarge by remember(store) { mutableStateOf(false) }
    var saving by remember(store) { mutableStateOf(false) }
    var deleting by remember(store) { mutableStateOf(false) }
    var deleteTarget by remember(store) { mutableStateOf<String?>(null) }
    var deleteError by remember(store) { mutableStateOf<String?>(null) }
    var renameTarget by remember(store) { mutableStateOf<String?>(null) }
    var renameName by remember(store) { mutableStateOf("") }
    var renaming by remember(store) { mutableStateOf(false) }
    var renameError by remember(store) { mutableStateOf<String?>(null) }
    var moving by remember(store) { mutableStateOf(false) }
    var moveTarget by remember(store) { mutableStateOf<String?>(null) }
    var moveDirectory by remember(store) { mutableStateOf("") }
    var moveError by remember(store) { mutableStateOf<String?>(null) }
    var creating by remember(store) { mutableStateOf(false) }
    var createMode by remember(store) { mutableStateOf(false) }
    var createDirectoryMode by remember(store) { mutableStateOf(false) }
    var createName by remember(store) { mutableStateOf("") }
    var createError by remember(store) { mutableStateOf<String?>(null) }
    var searchQuery by remember(store) { mutableStateOf("") }
    var searchResult by remember(store) { mutableStateOf<WorkspaceSearchResult?>(null) }
    var searching by remember(store) { mutableStateOf(false) }
    var searchError by remember(store) { mutableStateOf<String?>(null) }
    var saveError by remember(store) { mutableStateOf<String?>(null) }
    var savedNotice by remember(store) { mutableStateOf<String?>(null) }
    var navigationNotice by remember(store) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(store, directory, reloadRevision) {
        listing = true
        entries = null
        listError = null
        try {
            entries = store.list(directory)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            listError = "无法读取此目录。请重试或返回上级目录。"
        } finally {
            listing = false
        }
    }

    LaunchedEffect(store, selectedPath) {
        val path = selectedPath ?: run {
            loadedPath = null
            draft = ""
            originalContent = null
            reading = false
            readError = null
            fileTooLarge = false
            saveError = null
            savedNotice = null
            return@LaunchedEffect
        }
        loadedPath = null
        draft = ""
        originalContent = null
        readError = null
        saveError = null
        savedNotice = null
        fileTooLarge = false
        if (!WorkspaceFileTools.isSafeRelativePath(path) || path.isBlank()) {
            readError = "此文件路径不安全，无法读取。"
            return@LaunchedEffect
        }
        reading = true
        try {
            val content = store.readText(path, WorkspaceFileTools.MAX_READ_CHARS)
            loadedPath = path
            fileTooLarge = content.length > WorkspaceFileTools.MAX_READ_CHARS
            draft = content.take(WorkspaceFileTools.MAX_READ_CHARS)
            if (!fileTooLarge) originalContent = content
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            readError = "无法读取此文件。它可能不是 UTF-8 文本，或已超出存储权限。"
        } finally {
            reading = false
        }
    }

    val dirty = originalContent != null && draft != originalContent
    val busy = saving || deleting || renaming || moving || creating || searching
    val canSave = loadedPath == selectedPath && dirty && !fileTooLarge && !reading && !busy &&
        draft.length <= WorkspaceFileTools.MAX_WRITE_CHARS
    val requestDismiss = {
        if (dirty) navigationNotice = "有未保存的修改。请先保存，或明确放弃编辑后再关闭。"
        else onDismiss()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) requestDismiss() },
        title = { Text("Workspace 文件") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (directory.isBlank()) "Workspace 根目录" else "Workspace / $directory",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TextButton(
                        enabled = directory.isNotBlank() && !listing && !busy && !dirty,
                        onClick = {
                            directory = directory.substringBeforeLast('/', "")
                            selectedPath = null
                            searchResult = null
                        },
                    ) { Text("上级") }
                    TextButton(
                        enabled = !listing && !busy && !dirty,
                        onClick = { selectedPath = null; reloadRevision++ },
                    ) { Text("刷新") }
                    TextButton(
                        enabled = !listing && !busy && !dirty,
                        onClick = {
                            createMode = !createMode
                            createDirectoryMode = false
                            createName = ""
                            createError = null
                        },
                    ) { Text(if (createMode) "取消新建" else "新建文件") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it; searchError = null; searchResult = null },
                        label = { Text("搜索 Workspace 文件") },
                        singleLine = true,
                        enabled = !busy && !dirty,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !busy && !dirty && searchQuery.isNotBlank(),
                        onClick = {
                            val query = searchQuery
                            scope.launch {
                                searching = true
                                searchError = null
                                searchResult = null
                                try {
                                    searchResult = WorkspaceFileTools.search(store, directory, query)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    searchError = "搜索失败。请检查 Workspace 存储权限后重试。"
                                } finally {
                                    searching = false
                                }
                            }
                        },
                    ) { Text(if (searching) "搜索中…" else "搜索") }
                }
                searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (createMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { createDirectoryMode = false; createError = null }, enabled = !creating) {
                            Text(if (createDirectoryMode) "新建文件" else "文件")
                        }
                        TextButton(onClick = { createDirectoryMode = true; createError = null }, enabled = !creating) {
                            Text(if (createDirectoryMode) "文件夹" else "新建文件夹")
                        }
                    }
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it; createError = null },
                        label = { Text(if (createDirectoryMode) "文件夹名称" else "文件名") },
                        singleLine = true,
                        enabled = !creating,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    createError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(
                        enabled = !creating && createName.isNotBlank(),
                        onClick = {
                            val name = createName.trim()
                            val path = if (directory.isBlank()) name else "$directory/$name"
                            if (name != createName || name.isBlank() || name == "." || name == ".." ||
                                '/' in name || '\\' in name || !WorkspaceFileTools.isSafeRelativePath(path)
                            ) {
                                createError = "请输入不含路径分隔符的安全文件名。"
                            } else {
                                scope.launch {
                                    creating = true
                                    createError = null
                                    try {
                                        if (createDirectoryMode) store.createDirectory(path) else store.createTextFile(path)
                                        createMode = false
                                        if (createDirectoryMode) {
                                            directory = path
                                            selectedPath = null
                                            searchResult = null
                                        } else {
                                            selectedPath = path
                                        }
                                        reloadRevision++
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        createError = "无法创建文件。该名称可能已存在，或 Workspace 存储不可写。"
                                    } finally {
                                        creating = false
                                    }
                                }
                            }
                        },
                    ) {
                        Text(
                            if (creating) "创建中…"
                            else if (createDirectoryMode) "创建文件夹"
                            else "创建空文件",
                        )
                    }
                }
                when {
                    searching -> Text("正在搜索文件…", style = MaterialTheme.typography.bodySmall)
                    searchResult != null -> {
                        val result = searchResult!!
                        Text("搜索到 ${result.matches.size} 条，检查了 ${result.filesScanned} 个文件。", style = MaterialTheme.typography.bodySmall)
                        if (result.truncated) Text("结果已达到安全扫描上限。", style = MaterialTheme.typography.bodySmall)
                        if (result.matches.isEmpty()) Text("没有找到匹配内容。", style = MaterialTheme.typography.bodySmall)
                        result.matches.forEach { match ->
                            Card(
                                Modifier.fillMaxWidth().clickable(enabled = !busy && !dirty && !createMode) {
                                    selectedPath = match.path
                                },
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
                                    Text("${match.path}:${match.line}", style = MaterialTheme.typography.labelMedium)
                                    Text(match.snippet, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    listing -> Text("正在读取目录…", style = MaterialTheme.typography.bodySmall)
                    listError != null -> {
                        Text(listError!!, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { reloadRevision++ }) { Text("重试") }
                    }
                    entries.isNullOrEmpty() -> Text("此目录为空。", style = MaterialTheme.typography.bodySmall)
                    else -> {
                        entries.orEmpty().take(WorkspaceFileTools.MAX_ENTRIES).forEach { entry ->
                            Card(
                                Modifier.fillMaxWidth().clickable(enabled = !busy && !dirty && !createMode) {
                                    if (!WorkspaceFileTools.isSafeRelativePath(entry.path) || entry.path.isBlank()) {
                                        listError = "存储返回了不安全的路径，已阻止打开。"
                                    } else if (entry.directory) {
                                        directory = entry.path
                                        selectedPath = null
                                        searchResult = null
                                    } else {
                                        selectedPath = entry.path
                                    }
                                },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(if (entry.directory) "文件夹" else "文件", style = MaterialTheme.typography.labelSmall)
                                    Text(entry.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    if (!entry.directory) Text("${entry.sizeBytes} B", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (entries.orEmpty().size > WorkspaceFileTools.MAX_ENTRIES) {
                            Text("目录项目超过 ${WorkspaceFileTools.MAX_ENTRIES} 项，仅显示前 ${WorkspaceFileTools.MAX_ENTRIES} 项。")
                        }
                    }
                }

                selectedPath?.let { path ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(path, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(
                            enabled = !busy && !reading && !dirty,
                            onClick = {
                                renameTarget = path
                                renameName = path.substringAfterLast('/')
                                renameError = null
                            },
                        ) { Text("重命名") }
                        TextButton(
                            enabled = !busy && !reading && !dirty,
                            onClick = { deleteTarget = path; deleteError = null },
                        ) { Text("删除文件") }
                        TextButton(
                            enabled = !busy && !reading && !dirty,
                            onClick = {
                                moveTarget = path
                                moveDirectory = directory
                                moveError = null
                            },
                        ) { Text("移动文件") }
                    }
                    when {
                        reading -> Text("正在读取文件…", style = MaterialTheme.typography.bodySmall)
                        readError != null -> Text(readError!!, color = MaterialTheme.colorScheme.error)
                        loadedPath == path -> {
                            if (fileTooLarge) {
                                Text(
                                    "文件超过 ${WorkspaceFileTools.MAX_READ_CHARS} 字符，只显示安全预览；请使用其他工具处理完整文件。",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { next ->
                                    if (next.length <= WorkspaceFileTools.MAX_WRITE_CHARS) {
                                        draft = next
                                        saveError = null
                                        savedNotice = null
                                    }
                                },
                                label = { Text("UTF-8 文本") },
                                enabled = !busy && !fileTooLarge,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 190.dp, max = 300.dp),
                            )
                            Text(
                                "${draft.length} / ${WorkspaceFileTools.MAX_WRITE_CHARS} 字符",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    readError?.let { TextButton(enabled = !reading, onClick = { reloadRevision++ }) { Text("重试读取") } }
                    saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    savedNotice?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                }
                if (dirty) {
                    Text(
                        navigationNotice ?: "有未保存的修改。保存后可继续浏览；如要放弃编辑，请先明确确认。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            draft = originalContent.orEmpty()
                            navigationNotice = null
                        },
                    ) { Text("放弃未保存修改") }
                } else {
                    navigationNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (selectedPath != null) {
                Button(
                    enabled = canSave,
                    onClick = {
                        val path = selectedPath ?: return@Button
                        val content = draft
                        if (!WorkspaceFileTools.isSafeRelativePath(path) || path.isBlank()) {
                            saveError = "此文件路径不安全，已阻止保存。"
                        } else if (content.length > WorkspaceFileTools.MAX_WRITE_CHARS) {
                            saveError = "内容超过 ${WorkspaceFileTools.MAX_WRITE_CHARS} 字符限制。"
                        } else {
                            scope.launch {
                                saving = true
                                saveError = null
                                savedNotice = null
                                try {
                                    store.writeText(path, content)
                                    if (selectedPath == path) {
                                        originalContent = content
                                        savedNotice = "文件已保存。"
                                    }
                                    reloadRevision++
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    saveError = "保存失败。请检查 Workspace 存储权限后重试。"
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                ) { Text(if (saving) "保存中…" else "保存") }
            } else {
                TextButton(onClick = requestDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (selectedPath != null) TextButton(enabled = !busy, onClick = requestDismiss) { Text("关闭") }
        },
    )

    deleteTarget?.let { path ->
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteTarget = null },
            title = { Text("删除 Workspace 文件？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将永久删除 $path。此操作无法撤销，也不会删除文件夹。")
                    deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(
                    enabled = !deleting,
                    onClick = {
                        if (!WorkspaceFileTools.isSafeRelativePath(path) || path.isBlank()) {
                            deleteError = "此文件路径不安全，已阻止删除。"
                        } else {
                            scope.launch {
                                deleting = true
                                deleteError = null
                                try {
                                    store.deleteTextFile(path)
                                    if (selectedPath == path) selectedPath = null
                                    searchResult = null
                                    reloadRevision++
                                    deleteTarget = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    deleteError = "无法删除此文件。请检查 Workspace 存储权限后重试。"
                                } finally {
                                    deleting = false
                                }
                            }
                        }
                    },
                ) { Text(if (deleting) "删除中…" else "永久删除") }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }

    renameTarget?.let { path ->
        val isValidName = WorkspaceFileTools.isSafeFileName(renameName) &&
            renameName == renameName.trim() && renameName != path.substringAfterLast('/')
        AlertDialog(
            onDismissRequest = { if (!renaming) renameTarget = null },
            title = { Text("重命名 Workspace 文件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("文件仅会在当前目录内重命名，不会移动或覆盖其他项目。")
                    OutlinedTextField(
                        value = renameName,
                        onValueChange = { renameName = it; renameError = null },
                        label = { Text("新文件名") },
                        singleLine = true,
                        enabled = !renaming,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    renameError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (!isValidName && renameError == null) {
                        Text("请输入不同的文件名；不能包含路径分隔符或路径跳转。", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !renaming && isValidName,
                    onClick = {
                        val newName = renameName
                        if (!WorkspaceFileTools.isSafeRelativePath(path) || path.isBlank() ||
                            !WorkspaceFileTools.isSafeFileName(newName) || newName == path.substringAfterLast('/')
                        ) {
                            renameError = "文件路径或新文件名不安全，已阻止重命名。"
                        } else {
                            scope.launch {
                                renaming = true
                                renameError = null
                                try {
                                    store.renameTextFile(path, newName)
                                    val parent = path.substringBeforeLast('/', "")
                                    selectedPath = if (parent.isEmpty()) newName else "$parent/$newName"
                                    searchResult = null
                                    reloadRevision++
                                    renameTarget = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    renameError = "无法重命名此文件。目标名称可能已存在，或 Workspace 存储不可写。"
                                } finally {
                                    renaming = false
                                }
                            }
                        }
                    },
                ) { Text(if (renaming) "重命名中…" else "确认重命名") }
            },
            dismissButton = {
                TextButton(enabled = !renaming, onClick = { renameTarget = null }) { Text("取消") }
            },
        )
    }

    moveTarget?.let { path ->
        AlertDialog(
            onDismissRequest = { if (!moving) moveTarget = null },
            title = { Text("移动 Workspace 文件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("移动 $path 到已有文件夹。目标已存在同名文件时不会覆盖。")
                    OutlinedTextField(
                        value = moveDirectory,
                        onValueChange = { moveDirectory = it; moveError = null },
                        label = { Text("目标目录路径") },
                        supportingText = { Text("留空表示 Workspace 根目录") },
                        enabled = !moving,
                        singleLine = true,
                    )
                    Text("可选目标文件夹", style = MaterialTheme.typography.labelMedium)
                    TextButton(enabled = !moving, onClick = { moveDirectory = ""; moveError = null }) {
                        Text("Workspace 根目录")
                    }
                    entries.orEmpty().asSequence()
                        .filter(WorkspaceFileEntry::directory)
                        .take(WorkspaceFileTools.MAX_ENTRIES)
                        .forEach { entry ->
                            TextButton(
                                enabled = !moving,
                                onClick = { moveDirectory = entry.path; moveError = null },
                            ) { Text(entry.path) }
                        }
                    moveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(
                    enabled = !moving,
                    onClick = {
                        val destinationDirectory = moveDirectory.trim()
                        if (!WorkspaceFileTools.isSafeRelativePath(destinationDirectory)) {
                            moveError = "目标目录路径不安全。"
                        } else {
                            scope.launch {
                                moving = true
                                moveError = null
                                try {
                                    store.moveTextFile(path, destinationDirectory)
                                    val name = path.substringAfterLast('/')
                                    val destinationPath = if (destinationDirectory.isEmpty()) name else "$destinationDirectory/$name"
                                    directory = destinationDirectory
                                    selectedPath = destinationPath
                                    searchResult = null
                                    reloadRevision++
                                    moveTarget = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    moveError = "移动失败。请确认目标是 Workspace 中已有的文件夹，且不存在同名文件。"
                                } finally {
                                    moving = false
                                }
                            }
                        }
                    },
                ) { Text(if (moving) "移动中…" else "移动文件") }
            },
            dismissButton = {
                TextButton(enabled = !moving, onClick = { moveTarget = null }) { Text("取消") }
            },
        )
    }
}
