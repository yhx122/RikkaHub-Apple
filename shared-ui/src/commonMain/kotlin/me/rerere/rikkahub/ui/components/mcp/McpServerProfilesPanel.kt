package me.rerere.rikkahub.ui.components.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalog
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.migration.validateMcpServerProfile
import me.rerere.rikkahub.shared.core.tools.McpHttpTransport
import kotlinx.serialization.json.JsonObject
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Edits non-secret MCP server metadata; secret header values stay in the platform vault. */
@OptIn(ExperimentalUuidApi::class)
@Composable
fun McpServerProfilesPanel(
    catalog: AndroidMcpServerCatalog,
    saving: Boolean = false,
    onSave: (AndroidMcpServerConfigRecord) -> Boolean,
    onRemove: (String) -> Boolean,
    modifier: Modifier = Modifier,
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<AndroidMcpServerConfigRecord?>(null) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var transport by remember { mutableStateOf(McpHttpTransport.STREAMABLE_HTTP) }
    var enabled by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val editing = catalog.servers.firstOrNull { it.id == editingId }

    fun begin(record: AndroidMcpServerConfigRecord?) {
        editingId = record?.id
        creating = record == null
        name = record?.name.orEmpty()
        url = record?.url.orEmpty()
        transport = record?.transport ?: McpHttpTransport.STREAMABLE_HTTP
        enabled = record?.enabled ?: true
        error = null
    }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MCP 服务器", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Button(enabled = !saving && !creating && editingId == null, onClick = { begin(null) }) { Text("添加") }
        }
        if (catalog.servers.isEmpty() && !creating) Text("尚未配置 MCP 服务器。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        catalog.servers.forEach { server ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(server.name.ifBlank { server.id }, style = MaterialTheme.typography.titleSmall)
                    Text(server.url, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${if (server.transport == McpHttpTransport.SSE) "SSE" else "Streamable HTTP"} · ${if (server.enabled) "已启用" else "已停用"}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (server.headerNames.isNotEmpty() || server.requiresAuthorization) {
                        Text(
                            "已导入 ${server.headerNames.size} 个请求头名称${if (server.requiresAuthorization) "，需要授权" else ""}；密钥值未保存到此配置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !saving, onClick = { begin(server) }) { Text("编辑") }
                        TextButton(enabled = !saving, onClick = { deleting = server; deleteError = null }) { Text("删除") }
                    }
                }
            }
        }
        if (creating || editingId != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (creating) "添加 MCP 服务器" else "编辑 MCP 服务器", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; error = null },
                        label = { Text("名称") },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; error = null },
                        label = { Text("HTTP(S) 地址") },
                        supportingText = { Text("请填写 MCP 服务器地址。地址中不能包含账号、密码或密钥参数。") },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("传输方式", style = MaterialTheme.typography.labelLarge)
                    McpTransportOption("Streamable HTTP", transport == McpHttpTransport.STREAMABLE_HTTP, !saving) {
                        transport = McpHttpTransport.STREAMABLE_HTTP
                    }
                    McpTransportOption("SSE", transport == McpHttpTransport.SSE, !saving) {
                        transport = McpHttpTransport.SSE
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("启用服务器", modifier = Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = { enabled = it }, enabled = !saving)
                    }
                    Text(
                        "此页面只保存地址和传输设置。授权请求头值不会在这里收集或保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !saving, onClick = {
                            val validation = validateMcpServerProfile(name, url, catalog.servers, editingId)
                            if (validation != null) {
                                error = validation
                            } else {
                                val existing = editing
                                val record = AndroidMcpServerConfigRecord(
                                    id = existing?.id ?: Uuid.random().toString(),
                                    name = name.trim(),
                                    url = url.trim(),
                                    transport = transport,
                                    enabled = enabled,
                                    headerNames = existing?.headerNames.orEmpty(),
                                    tools = existing?.tools.orEmpty(),
                                    requiresAuthorization = existing?.requiresAuthorization ?: false,
                                    unknownFields = existing?.unknownFields ?: JsonObject(emptyMap()),
                                    unknownCommonOptions = existing?.unknownCommonOptions ?: JsonObject(emptyMap()),
                                )
                                if (onSave(record)) {
                                    creating = false
                                    editingId = null
                                    error = null
                                } else error = "保存失败，请检查本地空间后重试。"
                            }
                        }) { Text("保存") }
                        TextButton(enabled = !saving, onClick = { creating = false; editingId = null; error = null }) { Text("取消") }
                    }
                }
            }
        }
    }

    deleting?.let { server ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除 MCP 服务器？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("将从助手可选服务器中移除「${server.name.ifBlank { server.id }}」。")
                    deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    if (onRemove(server.id)) { deleting = null; deleteError = null } else deleteError = "删除失败，请重试。"
                }) { Text("删除") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { deleting = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun McpTransportOption(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.RadioButton, enabled = enabled, onClick = onClick)
            .semantics { role = Role.RadioButton; contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(label)
    }
}

