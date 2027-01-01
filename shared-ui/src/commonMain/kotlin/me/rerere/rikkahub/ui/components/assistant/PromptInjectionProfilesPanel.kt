package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
                        if (selected) selectedModeInjectionIds + mode.id else selectedModeInjectionIds - mode.id,
                        selectedLorebookIds,
                    ) },
                    onEnabled = { enabled -> save({ repository.upsertModeInjection(mode.copy(enabled = enabled)) }, "模式注入已保存。") },
                    onDelete = { save({ repository.deleteModeInjection(mode.id) }, "模式注入已删除。") },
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
                        if (selected) selectedLorebookIds + book.id else selectedLorebookIds - book.id,
                    ) },
                    onEnabled = { enabled -> save({ repository.upsertLorebook(book.copy(enabled = enabled)) }, "Lorebook 已保存。") },
                    onDelete = { save({ repository.deleteLorebook(book.id) }, "Lorebook 已删除。") },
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
    if (createLorebook) CreateLorebookDialog(
        onDismiss = { createLorebook = false },
        onCreate = { name, keyword, content ->
            createLorebook = false
            save({
                repository.upsertLorebook(PromptLorebook(
                    id = newPromptInjectionId(),
                    name = name,
                    entries = listOf(PromptInjection.Keyword(id = newPromptInjectionId(), name = name, keywords = listOf(keyword), content = content)),
                ))
            }, "Lorebook 已创建。")
        },
    )
}

@Composable
private fun InjectionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onSelected: (Boolean) -> Unit,
    onEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = selected, onCheckedChange = onSelected, enabled = enabled)
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = { onEnabled(!enabled) }) { Text(if (enabled) "停用" else "启用") }
            TextButton(onClick = onDelete) { Text("删除") }
        }
        if (subtitle.isNotBlank()) Text(subtitle, modifier = Modifier.padding(start = 48.dp), maxLines = 3, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CreateModeDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增模式注入") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true)
            OutlinedTextField(content, { content = it }, label = { Text("注入内容") }, minLines = 3)
        } },
        confirmButton = { TextButton(onClick = { onCreate(name.trim(), content.trim()) }, enabled = name.isNotBlank() && content.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun CreateLorebookDialog(onDismiss: () -> Unit, onCreate: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增 Lorebook") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true)
            OutlinedTextField(keyword, { keyword = it }, label = { Text("触发关键词") }, singleLine = true)
            OutlinedTextField(content, { content = it }, label = { Text("注入内容") }, minLines = 3)
        } },
        confirmButton = { TextButton(onClick = { onCreate(name.trim(), keyword.trim(), content.trim()) }, enabled = name.isNotBlank() && keyword.isNotBlank() && content.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@OptIn(ExperimentalUuidApi::class)
private fun newPromptInjectionId(): String = Uuid.random().toString()
