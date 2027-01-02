package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.assistant.PromptInjection
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalog
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogRepository
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogResult
import me.rerere.rikkahub.shared.core.assistant.PromptLorebook
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Composable
fun PromptInjectionProfilesPanel(
    repository: PromptInjectionCatalogRepository,
    selectedModeInjectionIds: Set<String>,
    selectedLorebookIds: Set<String>,
    onSelectionChanged: (modeInjectionIds: Set<String>, lorebookIds: Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var catalog by remember(repository) { mutableStateOf(PromptInjectionCatalog()) }
    var status by remember(repository) { mutableStateOf<String?>(null) }
    var createMode by remember { mutableStateOf(false) }
    var createLorebook by remember { mutableStateOf(false) }
    var editingMode by remember { mutableStateOf<PromptInjection.Mode?>(null) }
    var editingLorebook by remember { mutableStateOf<PromptLorebook?>(null) }
    var loading by remember(repository) { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    suspend fun reload(message: String? = null) {
        when (val result = repository.load()) {
            is PromptInjectionCatalogResult.Success -> {
                catalog = result.catalog
                status = message
            }
            is PromptInjectionCatalogResult.Failure -> status = "读取注入配置失败：${result.reason}"
        }
        loading = false
    }

    LaunchedEffect(repository) { reload() }

    fun save(operation: suspend () -> PromptInjectionCatalogResult, success: String) {
        scope.launch {
            when (val result = operation()) {
                is PromptInjectionCatalogResult.Success -> {
                    catalog = result.catalog
                    status = success
                }
                is PromptInjectionCatalogResult.Failure -> status = "保存失败：${result.reason}"
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { createMode = true }, modifier = Modifier.weight(1f)) { Text("新增模式注入") }
            OutlinedButton(onClick = { createLorebook = true }, modifier = Modifier.weight(1f)) { Text("新增 Lorebook") }
        }
        Text("选中项会随该助手的聊天请求发送。Lorebook 关键词只匹配近期对话，不会改写本地历史记录。", style = MaterialTheme.typography.bodySmall)
        if (loading) Text("正在读取…")
        else if (catalog.modeInjections.isEmpty() && catalog.lorebooks.isEmpty()) Text("尚无模式注入或 Lorebook。")
        else LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (catalog.modeInjections.isNotEmpty()) item { Text("模式注入", style = MaterialTheme.typography.titleSmall) }
            items(catalog.modeInjections, key = { "mode:${it.id}" }) { mode ->
                InjectionRow(
                    title = mode.name.ifBlank { "未命名模式" },
                    subtitle = mode.content,
                    selected = mode.id in selectedModeInjectionIds,
                    enabled = mode.enabled,
                    onSelected = { selected -> onSelectionChanged(
                        updatePromptInjectionSelection(selectedModeInjectionIds, mode.id, selected),
                        selectedLorebookIds,
                    ) },
                    onEnabled = { enabled -> save({ repository.upsertModeInjection(mode.copy(enabled = enabled)) }, "模式注入已保存。") },
                    onEdit = { editingMode = mode },
                    onDelete = {
                        if (mode.id in selectedModeInjectionIds) onSelectionChanged(selectedModeInjectionIds - mode.id, selectedLorebookIds)
                        save({ repository.deleteModeInjection(mode.id) }, "模式注入已删除。")
                    },
                )
            }
            if (catalog.lorebooks.isNotEmpty()) item { Text("Lorebooks", style = MaterialTheme.typography.titleSmall) }
            items(catalog.lorebooks, key = { "book:${it.id}" }) { book ->
                InjectionRow(
                    title = book.name.ifBlank { "未命名 Lorebook" },
                    subtitle = book.entries.joinToString("；") { entry -> "${entry.keywords.joinToString(", ")} → ${entry.content}" },
                    selected = book.id in selectedLorebookIds,
                    enabled = book.enabled,
                    onSelected = { selected -> onSelectionChanged(
                        selectedModeInjectionIds,
                        updatePromptInjectionSelection(selectedLorebookIds, book.id, selected),
                    ) },
                    onEnabled = { enabled -> save({ repository.upsertLorebook(book.copy(enabled = enabled)) }, "Lorebook 已保存。") },
                    onEdit = { editingLorebook = book },
                    onDelete = {
                        if (book.id in selectedLorebookIds) onSelectionChanged(selectedModeInjectionIds, selectedLorebookIds - book.id)
                        save({ repository.deleteLorebook(book.id) }, "Lorebook 已删除。")
                    },
                )
            }
        }
        status?.let { Text(it, color = if (it.contains("失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
    }

    if (createMode) CreateModeDialog(
        onDismiss = { createMode = false },
        onCreate = { name, content ->
            createMode = false
            save({ repository.upsertModeInjection(PromptInjection.Mode(id = newPromptInjectionId(), name = name, content = content)) }, "模式注入已创建。")
        },
    )
    editingMode?.let { mode -> CreateModeDialog(
        initialName = mode.name,
        initialContent = mode.content,
        title = "编辑模式注入",
        onDismiss = { editingMode = null },
        onCreate = { name, content ->
            editingMode = null
            save({ repository.upsertModeInjection(mode.copy(name = name, content = content)) }, "模式注入已更新。")
        },
    ) }
    if (createLorebook) CreateLorebookDialog(
        onDismiss = { createLorebook = false },
        onCreate = { name, drafts ->
            createLorebook = false
            save({
                repository.upsertLorebook(PromptLorebook(
                    id = newPromptInjectionId(),
                    name = name,
                    entries = drafts.map { draft ->
                        PromptInjection.Keyword(
                            id = newPromptInjectionId(),
                            name = name,
                            keywords = parsePromptKeywords(draft.keywords),
                            content = draft.content.trim(),
                        )
                    },
                ))
            }, "Lorebook 已创建。")
        },
    )
    editingLorebook?.let { book -> CreateLorebookDialog(
        initial = book,
        onDismiss = { editingLorebook = null },
        onCreate = { name, drafts ->
            editingLorebook = null
            val nextBook = book.copy(
                name = name,
                entries = drafts.map { draft ->
                    val keywords = parsePromptKeywords(draft.keywords)
                    val content = draft.content.trim()
                    draft.original?.copy(name = name, keywords = keywords, content = content)
                        ?: PromptInjection.Keyword(id = newPromptInjectionId(), name = name, keywords = keywords, content = content)
                },
            )
            save({ repository.upsertLorebook(nextBook) }, "Lorebook 已更新。")
        },
    ) }
}

@Composable
private fun InjectionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onSelected: (Boolean) -> Unit,
    onEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = selected, onCheckedChange = onSelected)
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (!enabled) Text("已停用", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onEnabled(!enabled) }) { Text(if (enabled) "停用" else "启用") }
            TextButton(onClick = onEdit) { Text("编辑") }
            TextButton(onClick = onDelete) { Text("删除") }
        }
        if (subtitle.isNotBlank()) Text(subtitle, modifier = Modifier.padding(start = 48.dp), maxLines = 3, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CreateModeDialog(
    initialName: String = "",
    initialContent: String = "",
    title: String = "新增模式注入",
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit,
) {
    var name by remember(title, initialName) { mutableStateOf(initialName) }
    var content by remember(title, initialContent) { mutableStateOf(initialContent) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true)
            OutlinedTextField(content, { content = it }, label = { Text("注入内容") }, minLines = 3)
        } },
        confirmButton = { TextButton(onClick = { onCreate(name.trim(), content.trim()) }, enabled = name.isNotBlank() && content.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun CreateLorebookDialog(
    initial: PromptLorebook? = null,
    onDismiss: () -> Unit,
    onCreate: (String, List<LorebookEntryDraft>) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var entries by remember(initial) {
        val existingEntries = initial?.entries.orEmpty()
        mutableStateOf(
            if (existingEntries.isEmpty()) listOf(LorebookEntryDraft(null, "", ""))
            else existingEntries.map { LorebookEntryDraft(it, it.keywords.joinToString(", "), it.content) },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增 Lorebook" else "编辑 Lorebook") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                entries.forEachIndexed { index, entry ->
                    Text("条目 ${index + 1}", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(
                        entry.keywords,
                        { value -> entries = entries.mapIndexed { i, old -> if (i == index) old.copy(keywords = value) else old } },
                        label = { Text("触发关键词（逗号分隔）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        entry.content,
                        { value -> entries = entries.mapIndexed { i, old -> if (i == index) old.copy(content = value) else old } },
                        label = { Text("注入内容") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (entries.size > 1) TextButton(onClick = { entries = entries.filterIndexed { i, _ -> i != index } }) { Text("删除此条目") }
                }
                OutlinedButton(
                    onClick = { entries = entries + LorebookEntryDraft(null, "", "") },
                    enabled = entries.size < 64,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("添加条目") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim(), entries) },
                enabled = name.isNotBlank() && entries.all { parsePromptKeywords(it.keywords).isNotEmpty() && it.content.isNotBlank() },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private data class LorebookEntryDraft(
    val original: PromptInjection.Keyword?,
    val keywords: String,
    val content: String,
)

@OptIn(ExperimentalUuidApi::class)
private fun newPromptInjectionId(): String = Uuid.random().toString()

private fun parsePromptKeywords(value: String): List<String> =
    value.split(',').map(String::trim).filter(String::isNotEmpty).distinct().take(64)

/** A disabled definition may stay linked, but users must still be able to unlink it. */
internal fun updatePromptInjectionSelection(current: Set<String>, id: String, selected: Boolean): Set<String> =
    if (selected) current + id else current - id
