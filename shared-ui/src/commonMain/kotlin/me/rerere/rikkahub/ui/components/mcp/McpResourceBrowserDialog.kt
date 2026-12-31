package me.rerere.rikkahub.ui.components.mcp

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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.tools.McpRemoteResource
import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceContent

@Composable
internal fun McpResourceBrowserDialog(
    server: AndroidMcpServerConfigRecord,
    onListResources: suspend (AndroidMcpServerConfigRecord) -> List<McpRemoteResource>,
    onReadResource: suspend (AndroidMcpServerConfigRecord, String) -> List<McpRemoteResourceContent>,
    onDismiss: () -> Unit,
) {
    var resources by remember(server.id) { mutableStateOf<List<McpRemoteResource>?>(null) }
    var selectedUri by remember(server.id) { mutableStateOf<String?>(null) }
    var contents by remember(server.id) { mutableStateOf<List<McpRemoteResourceContent>?>(null) }
    var error by remember(server.id) { mutableStateOf<String?>(null) }
    var loading by remember(server.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(server.id) {
        loading = true
        error = null
        try {
            resources = onListResources(server)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message?.take(180)?.let { "读取 resources 失败：$it" } ?: "读取 resources 失败，请检查连接和授权。"
        } finally {
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("MCP Resources · ${server.name.ifBlank { server.id }}") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    loading && resources == null -> Text("正在读取资源…")
                    resources?.isEmpty() == true -> Text("服务器没有公开可读资源。")
                    resources != null -> resources.orEmpty().forEach { resource ->
                        Card(Modifier.fillMaxWidth().clickable(enabled = !loading) {
                            selectedUri = resource.uri
                            contents = null
                            error = null
                            loading = true
                            scope.launch {
                                try {
                                    contents = onReadResource(server, resource.uri)
                                    if (contents.orEmpty().none { !it.text.isNullOrBlank() || it.hasBlob }) {
                                        error = "资源没有可预览的内容。"
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.message?.take(180)?.let { "读取资源失败：$it" } ?: "读取资源失败，请稍后重试。"
                                } finally {
                                    loading = false
                                }
                            }
                        }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(resource.name, style = MaterialTheme.typography.titleSmall)
                                Text(resource.uri, style = MaterialTheme.typography.bodySmall)
                                resource.description.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                resource.mimeType?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
                if (loading && resources != null) Text("正在读取资源内容…")
                if (selectedUri != null && contents != null) {
                    Text("预览：$selectedUri", style = MaterialTheme.typography.titleSmall)
                    contents.orEmpty().forEach { content ->
                        content.text?.let { text ->
                            Card(Modifier.fillMaxWidth()) {
                                Text(
                                    text.take(MAX_RESOURCE_PREVIEW_CHARACTERS) + if (text.length > MAX_RESOURCE_PREVIEW_CHARACTERS) "\n…（预览已截断）" else "",
                                    Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (content.hasBlob) Text("二进制资源已读取，当前仅显示文本预览。", style = MaterialTheme.typography.bodySmall)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

private const val MAX_RESOURCE_PREVIEW_CHARACTERS = 64 * 1024
