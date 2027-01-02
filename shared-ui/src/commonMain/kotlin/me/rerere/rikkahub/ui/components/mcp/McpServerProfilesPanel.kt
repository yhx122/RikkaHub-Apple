package me.rerere.rikkahub.ui.components.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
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
import me.rerere.rikkahub.shared.core.tools.McpRemotePrompt
import me.rerere.rikkahub.shared.core.tools.McpRemotePromptResult
import me.rerere.rikkahub.shared.core.tools.McpRemoteResource
import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceContent
import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceTemplate
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.tools.McpServerCredentialNames
import me.rerere.rikkahub.shared.core.tools.McpAuthorizationChallengeRegistry
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Edits non-secret MCP server metadata; secret header values stay in the platform vault. */
@OptIn(ExperimentalUuidApi::class)
@Composable
fun McpServerProfilesPanel(
    catalog: AndroidMcpServerCatalog,
    credentialVault: CredentialVault,
    saving: Boolean = false,
    onSave: (AndroidMcpServerConfigRecord) -> Boolean,
    onRemove: (String) -> Boolean,
    onDisconnect: suspend (String) -> Unit = {},
    onTestConnection: suspend (AndroidMcpServerConfigRecord) -> McpProfileConnectionTestResult,
    onListPrompts: (suspend (AndroidMcpServerConfigRecord) -> List<McpRemotePrompt>)? = null,
    onGetPrompt: (suspend (AndroidMcpServerConfigRecord, String, JsonObject) -> McpRemotePromptResult)? = null,
    onPromptSelected: ((McpPromptDraftContent) -> Unit)? = null,
    onListResources: (suspend (AndroidMcpServerConfigRecord) -> List<McpRemoteResource>)? = null,
    onListResourceTemplates: (suspend (AndroidMcpServerConfigRecord) -> List<McpRemoteResourceTemplate>)? = null,
    onReadResource: (suspend (AndroidMcpServerConfigRecord, String) -> List<McpRemoteResourceContent>)? = null,
    onResourceSelected: ((String) -> Unit)? = null,
    onResourceImageSelected: ((ChatPart.Image) -> Unit)? = null,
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
    var headerName by remember { mutableStateOf("") }
    var headerValue by remember { mutableStateOf("") }
    var headerError by remember { mutableStateOf<String?>(null) }
    var credentialActionError by remember { mutableStateOf<String?>(null) }
    var credentialsRevision by remember { mutableStateOf(0) }
    var testingServerId by remember { mutableStateOf<String?>(null) }
    var connectionResults by remember { mutableStateOf<Map<String, McpProfileConnectionTestResult>>(emptyMap()) }
    val authorizationChallenges by McpAuthorizationChallengeRegistry.challenges.collectAsState()
    val latestCatalog by rememberUpdatedState(catalog)
    val latestCredentialsRevision by rememberUpdatedState(credentialsRevision)
    var promptServer by remember { mutableStateOf<AndroidMcpServerConfigRecord?>(null) }
    var resourceServer by remember { mutableStateOf<AndroidMcpServerConfigRecord?>(null) }
    val scope = rememberCoroutineScope()
    val editing = catalog.servers.firstOrNull { it.id == editingId }

    fun begin(record: AndroidMcpServerConfigRecord?) {
        editingId = record?.id
        creating = record == null
        name = record?.name.orEmpty()
        url = record?.url.orEmpty()
        transport = record?.transport ?: McpHttpTransport.STREAMABLE_HTTP
        enabled = record?.enabled ?: true
        error = null
        headerName = ""
        headerValue = ""
        headerError = null
    }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MCP 服务器", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Button(enabled = !saving && !creating && editingId == null, onClick = { begin(null) }) { Text("添加") }
        }
        if (catalog.servers.isEmpty() && !creating) Text("尚未配置 MCP 服务器。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        credentialActionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        catalog.servers.forEach { server ->
            val authStatus = remember(server, credentialsRevision) {
                mcpAuthenticationStatus(
                    server,
                    server.headerNames.filterTo(mutableSetOf()) { headerName ->
                        !credentialVault.getSecret(server.id, McpServerCredentialNames.header(headerName)).isNullOrBlank()
                    },
                )
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(server.name.ifBlank { server.id }, style = MaterialTheme.typography.titleSmall)
                    Text(server.url, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${if (server.transport == McpHttpTransport.SSE) "SSE" else "Streamable HTTP"} · ${if (server.enabled) "已启用" else "已停用"}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(authStatus.state.label(), style = MaterialTheme.typography.bodySmall)
                    connectionResults[server.id]?.let { result ->
                        Text(
                            result.label(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (result is McpProfileConnectionTestResult.Connected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        ((result as? McpProfileConnectionTestResult.AuthenticationChallenge)?.authorizationHints
                            ?: authorizationChallenges[server.id].takeIf {
                                result == McpProfileConnectionTestResult.AuthenticationRequired
                            })
                            ?.takeUnless { it.isEmpty }
                            ?.let { hints ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "服务器提供 OAuth 授权发现提示。应用不会自动打开这些地址，也不会向其转发 MCP 凭据。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    hints.resourceMetadataUrl?.let { url ->
                                        Text("资源元数据：$url", style = MaterialTheme.typography.bodySmall)
                                    }
                                    hints.authorizationServerUrls.forEach { url ->
                                        Text("授权服务器：$url", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                    }
                    TextButton(enabled = !saving && testingServerId == null, onClick = {
                        testingServerId = server.id
                        val testedCredentialsRevision = credentialsRevision
                        McpAuthorizationChallengeRegistry.clear(server.id)
                        connectionResults = connectionResults - server.id
                        scope.launch {
                            try {
                                val result = try {
                                    onTestConnection(server)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    McpProfileConnectionTestResult.Failed
                                }
                                val current = latestCatalog.servers.firstOrNull { it.id == server.id }
                                if (isCurrentMcpConnectionTestResult(
                                        tested = server,
                                        current = current,
                                        testedCredentialsRevision = testedCredentialsRevision,
                                        currentCredentialsRevision = latestCredentialsRevision,
                                    )
                                ) {
                                    connectionResults = connectionResults + (server.id to result)
                                }
                            } finally {
                                testingServerId = null
                            }
                        }
                    }) { Text(if (testingServerId == server.id) "正在测试…" else "测试连接") }
                    if (shouldOfferMcpCredentialRepair(authStatus, connectionResults[server.id])) {
                        TextButton(enabled = !saving, onClick = {
                            begin(server)
                            headerName = authStatus.missingHeaderNames.firstOrNull() ?: "Authorization"
                        }) { Text("补齐认证") }
                    }
                    if (server.headerNames.isNotEmpty() || server.requiresAuthorization) {
                        Text(
                            "已导入 ${server.headerNames.size} 个请求头名称${if (server.requiresAuthorization) "，需要授权" else ""}；密钥值未保存到此配置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    server.headerNames.forEach { storedHeaderName ->
                        val stored = remember(server.id, storedHeaderName, credentialsRevision) {
                            !credentialVault.getSecret(server.id, McpServerCredentialNames.header(storedHeaderName)).isNullOrBlank()
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(storedHeaderName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(if (stored) "已保存" else "未保存", style = MaterialTheme.typography.labelSmall)
                            TextButton(enabled = !saving, onClick = {
                                when (removeMcpHeaderCredential(server, storedHeaderName, credentialVault, onSave)) {
                                    McpHeaderCredentialRemovalResult.REMOVED -> {
                                        credentialActionError = null
                                        connectionResults = connectionResults - server.id
                                        credentialsRevision++
                                    }
                                    McpHeaderCredentialRemovalResult.VAULT_REMOVAL_FAILED ->
                                        credentialActionError = "请求头密钥移除失败，请重试。"
                                    McpHeaderCredentialRemovalResult.PROFILE_SAVE_FAILED ->
                                        credentialActionError = "请求头名称保存失败，原有密钥已保留。"
                                    McpHeaderCredentialRemovalResult.ROLLBACK_FAILED ->
                                        credentialActionError = "请求头名称保存失败，且原有密钥恢复失败；请重新保存密钥。"
                                }
                            }) { Text("移除") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onListPrompts != null && onGetPrompt != null && onPromptSelected != null) {
                            TextButton(
                                enabled = !saving && canBrowseMcpServer(server.enabled, testingServerId != null),
                                onClick = { promptServer = server },
                            ) { Text("Prompts") }
                        }
                        if (onListResources != null && onReadResource != null) {
                            TextButton(
                                enabled = !saving && canBrowseMcpServer(server.enabled, testingServerId != null),
                                onClick = { resourceServer = server },
                            ) { Text("Resources") }
                        }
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
                        "请求头名称保存在设置中；对应值只存入设备密钥库。",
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
                                    if (existing?.enabled == true && !record.enabled) {
                                        scope.launch { onDisconnect(record.id) }
                                    }
                                    McpAuthorizationChallengeRegistry.clear(record.id)
                                    connectionResults = invalidateMcpConnectionResultAfterProfileSave(connectionResults, existing, record)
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
        editing?.let { server ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("请求头密钥", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = headerName,
                        onValueChange = { headerName = it; headerError = null },
                        label = { Text("请求头名称") },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = headerValue,
                        onValueChange = { headerValue = it; headerError = null },
                        label = { Text("请求头值") },
                        supportingText = { Text("只会写入设备密钥库；保存后立即清空输入。") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    headerError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(enabled = !saving, onClick = {
                        val name = headerName.trim()
                        val value = headerValue
                        when {
                            !McpServerCredentialNames.isValidHeaderName(name) -> headerError = "请求头名称无效。"
                            !McpServerCredentialNames.isValidHeaderValue(value) -> headerError = "请求头值不能为空，也不能包含控制字符。"
                            else -> {
                                when (saveMcpHeaderCredential(server, name, value, credentialVault, onSave)) {
                                    McpHeaderCredentialSaveResult.SAVED -> {
                                        McpAuthorizationChallengeRegistry.clear(server.id)
                                        headerName = ""
                                        headerValue = ""
                                        headerError = null
                                        connectionResults = connectionResults - server.id
                                        credentialsRevision++
                                    }
                                    McpHeaderCredentialSaveResult.VAULT_SAVE_FAILED ->
                                        headerError = "密钥库保存失败，请重试。"
                                    McpHeaderCredentialSaveResult.PROFILE_SAVE_FAILED -> {
                                        headerValue = ""
                                        headerError = "请求头名称保存失败，原有密钥已保留且新输入已清除。"
                                    }
                                    McpHeaderCredentialSaveResult.ROLLBACK_FAILED -> {
                                        headerValue = ""
                                        headerError = "请求头名称保存失败，密钥回滚失败；请检查并重新保存密钥。"
                                    }
                                }
                            }
                        }
                    }) { Text(if (server.headerNames.any { it.equals(headerName.trim(), ignoreCase = true) }) "更新密钥" else "保存密钥") }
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
                    when (removeMcpServerWithCredentials(server, credentialVault, onRemove)) {
                        McpServerRemovalResult.REMOVED -> {
                            scope.launch { onDisconnect(server.id) }
                            McpAuthorizationChallengeRegistry.clear(server.id)
                            deleting = null
                            deleteError = null
                            credentialActionError = null
                            connectionResults = connectionResults - server.id
                            credentialsRevision++
                        }
                        McpServerRemovalResult.CREDENTIAL_REMOVAL_FAILED ->
                            deleteError = "请求头密钥移除失败，服务器未删除；请重试。"
                        McpServerRemovalResult.CATALOG_REMOVE_FAILED ->
                            deleteError = "服务器配置删除失败，关联密钥已恢复。"
                        McpServerRemovalResult.ROLLBACK_FAILED ->
                            deleteError = "服务器配置删除失败，且部分密钥恢复失败；请重新配置认证。"
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { deleting = null }) { Text("取消") } },
        )
    }

    promptServer?.let { server ->
        val listPrompts = onListPrompts
        val getPrompt = onGetPrompt
        val usePrompt = onPromptSelected
        if (listPrompts != null && getPrompt != null && usePrompt != null) {
            McpPromptPickerDialog(
                server = server,
                onListPrompts = listPrompts,
                onGetPrompt = getPrompt,
                onUseDraft = usePrompt,
                onDismiss = { promptServer = null },
            )
        } else {
            promptServer = null
        }
    }
    resourceServer?.let { server ->
        val listResources = onListResources
        val readResource = onReadResource
        if (listResources != null && readResource != null) {
            McpResourceBrowserDialog(
                server = server,
                onListResources = listResources,
                onListResourceTemplates = onListResourceTemplates,
                onReadResource = readResource,
                onUseText = onResourceSelected,
                onUseImage = onResourceImageSelected,
                onDismiss = { resourceServer = null },
            )
        } else {
            resourceServer = null
        }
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

