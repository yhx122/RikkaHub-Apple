package me.rerere.rikkahub.ui.components.mcp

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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.tools.McpPromptArgument
import me.rerere.rikkahub.shared.core.tools.McpRemotePrompt
import me.rerere.rikkahub.shared.core.tools.McpRemotePromptResult

@Composable
internal fun McpPromptPickerDialog(
    server: AndroidMcpServerConfigRecord,
    onListPrompts: suspend (AndroidMcpServerConfigRecord) -> List<McpRemotePrompt>,
    onGetPrompt: suspend (AndroidMcpServerConfigRecord, String, JsonObject) -> McpRemotePromptResult,
    onUseDraft: (McpPromptDraftContent) -> Unit,
    onDismiss: () -> Unit,
) {
    var prompts by remember(server.id) { mutableStateOf<List<McpRemotePrompt>?>(null) }
    var selected by remember(server.id) { mutableStateOf<McpRemotePrompt?>(null) }
    var arguments by remember(server.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var draft by remember(server.id) { mutableStateOf<McpPromptDraftContent?>(null) }
    var error by remember(server.id) { mutableStateOf<String?>(null) }
    var loading by remember(server.id) { mutableStateOf(false) }
    var reloadAttempt by remember(server.id) { mutableStateOf(0) }
    var previewRequestRevision by remember(server.id) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(server.id, reloadAttempt) {
        previewRequestRevision++
        prompts = null
        selected = null
        arguments = emptyMap()
        draft = null
        loading = true
        error = null
        try {
            prompts = onListPrompts(server)
            selected = prompts?.firstOrNull()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message?.take(180)?.let { "读取 prompts 失败：$it" } ?: "读取 prompts 失败，请检查连接和授权。"
        } finally {
            loading = false
        }
    }

    val missingRequiredArgument = selected?.arguments.orEmpty().firstOrNull { argument ->
        argument.required && arguments[argument.name].isNullOrBlank()
    }
    val insertableDraft = draft?.let { content ->
        val safeText = mcpPromptInsertionText(content.text)
        if (safeText != null || content.imageParts.isNotEmpty()) content.copy(text = safeText.orEmpty()) else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("MCP Prompts · ${server.name.ifBlank { server.id }}") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(enabled = canRefreshMcpCatalog(loading), onClick = { reloadAttempt++ }) {
                    Text(if (loading) "正在刷新 Prompts…" else "刷新 Prompts")
                }
                when {
                    loading && prompts == null -> Text("正在读取服务器 prompts…")
                    prompts?.isEmpty() == true -> Text("此服务器没有可用的 prompts。")
                }
                if (shouldOfferMcpBrowserRetry(loading, prompts != null, error)) {
                    TextButton(enabled = !loading, onClick = { reloadAttempt++ }) { Text("重试读取 prompts") }
                }
                prompts?.forEach { prompt ->
                    Card(
                        onClick = {
                            previewRequestRevision++
                            loading = false
                            selected = prompt
                            arguments = emptyMap()
                            draft = null
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = if (selected?.name == prompt.name) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(prompt.name, style = MaterialTheme.typography.titleSmall)
                            if (prompt.description.isNotBlank()) Text(prompt.description, style = MaterialTheme.typography.bodySmall)
                            if (selected?.name == prompt.name) Text("已选择", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                selected?.let { prompt ->
                    if (prompt.arguments.isNotEmpty()) {
                        Text("参数", style = MaterialTheme.typography.titleSmall)
                        prompt.arguments.forEach { argument -> PromptArgumentField(argument, arguments) { value ->
                            previewRequestRevision++
                            loading = false
                            arguments = arguments + (argument.name to value)
                            draft = null
                            error = null
                        } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !loading && missingRequiredArgument == null, onClick = {
                            previewRequestRevision++
                            val request = McpPromptPreviewRequest(prompt.name, arguments.toMap(), previewRequestRevision)
                            loading = true
                            draft = null
                            error = null
                            scope.launch {
                                try {
                                    val requestArguments = JsonObject(request.arguments.filterValues(String::isNotBlank).mapValues { JsonPrimitive(it.value) })
                                    val result = onGetPrompt(server, prompt.name, requestArguments)
                                    if (isCurrentMcpPromptPreviewRequest(request, selected?.name, arguments, previewRequestRevision)) {
                                        draft = try {
                                            mcpPromptDraftContent(result)
                                        } catch (failure: IllegalArgumentException) {
                                            error = failure.message ?: "Prompt 内容超出可插入范围。"
                                            null
                                        }
                                        if (draft == null && error == null) error = "Prompt 没有可插入的内容。"
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (isCurrentMcpPromptPreviewRequest(request, selected?.name, arguments, previewRequestRevision)) {
                                        error = failure.message?.take(180)?.let { "获取 prompt 失败：$it" } ?: "获取 prompt 失败，请检查服务器连接。"
                                    }
                                } finally {
                                    if (isCurrentMcpPromptPreviewRequest(request, selected?.name, arguments, previewRequestRevision)) {
                                        loading = false
                                    }
                                }
                            }
                        }) { Text(if (loading) "正在获取…" else "预览") }
                        if (insertableDraft != null) Button(enabled = !loading, onClick = { onUseDraft(insertableDraft); onDismiss() }) { Text("插入聊天") }
                    }
                    missingRequiredArgument?.let { Text("请填写必填参数：${it.name}", color = MaterialTheme.colorScheme.error) }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                draft?.let { preview ->
                    Text("预览", style = MaterialTheme.typography.titleSmall)
                    Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (preview.text.isNotBlank()) Text(preview.text, style = MaterialTheme.typography.bodySmall)
                        if (preview.imageParts.isNotEmpty()) Text("包含 ${preview.imageParts.size} 张图片，将作为聊天附件发送。", style = MaterialTheme.typography.bodySmall)
                    }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun PromptArgumentField(
    argument: McpPromptArgument,
    values: Map<String, String>,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = values[argument.name].orEmpty(),
        onValueChange = onChange,
        label = { Text(if (argument.required) "${argument.name} *" else argument.name) },
        supportingText = { if (argument.description.isNotBlank()) Text(argument.description) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
