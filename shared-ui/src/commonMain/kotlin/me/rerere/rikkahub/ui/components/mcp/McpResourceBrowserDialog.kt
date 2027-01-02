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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.tools.McpRemoteResource
import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceContent
import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceTemplate
import me.rerere.rikkahub.shared.core.tools.rasterImageDataUri
import me.rerere.rikkahub.shared.core.chat.ChatPart

@Composable
internal fun McpResourceBrowserDialog(
    server: AndroidMcpServerConfigRecord,
    onListResources: suspend (AndroidMcpServerConfigRecord) -> List<McpRemoteResource>,
    onListResourceTemplates: (suspend (AndroidMcpServerConfigRecord) -> List<McpRemoteResourceTemplate>)? = null,
    onReadResource: suspend (AndroidMcpServerConfigRecord, String) -> List<McpRemoteResourceContent>,
    onUseText: ((String) -> Unit)? = null,
    onUseImage: ((ChatPart.Image) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var resources by remember(server.id) { mutableStateOf<List<McpRemoteResource>?>(null) }
    var templates by remember(server.id) { mutableStateOf<List<McpRemoteResourceTemplate>?>(null) }
    var selectedUri by remember(server.id) { mutableStateOf<String?>(null) }
    var selectedTemplate by remember(server.id) { mutableStateOf<McpRemoteResourceTemplate?>(null) }
    var uriDraft by remember(server.id) { mutableStateOf("") }
    var contents by remember(server.id) { mutableStateOf<List<McpRemoteResourceContent>?>(null) }
    var error by remember(server.id) { mutableStateOf<String?>(null) }
    var templateError by remember(server.id) { mutableStateOf<String?>(null) }
    var catalogLoading by remember(server.id) { mutableStateOf(false) }
    var resourceLoading by remember(server.id) { mutableStateOf(false) }
    var reloadAttempt by remember(server.id) { mutableStateOf(0) }
    var readRequestRevision by remember(server.id) { mutableStateOf(0) }
    var copiedResourceUri by remember(server.id) { mutableStateOf<String?>(null) }
    var copiedImageResourceUri by remember(server.id) { mutableStateOf<String?>(null) }
    var insertedResourceUri by remember(server.id) { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(server.id, reloadAttempt) {
        readRequestRevision++
        resources = null
        templates = null
        selectedUri = null
        selectedTemplate = null
        uriDraft = ""
        contents = null
        copiedResourceUri = null
        copiedImageResourceUri = null
        insertedResourceUri = null
        catalogLoading = true
        error = null
        templateError = null
        try {
            resources = onListResources(server)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message?.take(180)?.let { "读取 resources 失败：$it" } ?: "读取 resources 失败，请检查连接和授权。"
        }
        val listTemplates = onListResourceTemplates
        if (listTemplates != null) {
            try {
                templates = listTemplates(server)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                templateError = failure.message?.take(180)?.let { "读取资源模板失败：$it" }
                    ?: "读取资源模板失败，请检查连接和服务器能力。"
            }
        }
        catalogLoading = false
    }

    fun readResource(uri: String) {
        readRequestRevision++
        val request = McpResourceReadRequest(uri.trim(), readRequestRevision)
        selectedUri = request.uri
        selectedTemplate = null
        uriDraft = request.uri
        contents = null
        copiedResourceUri = null
        copiedImageResourceUri = null
        insertedResourceUri = null
        error = null
        resourceLoading = true
        scope.launch {
            try {
                val result = onReadResource(server, request.uri)
                if (isCurrentMcpResourceReadRequest(request, selectedUri, readRequestRevision)) {
                    contents = result
                    if (result.none { !it.text.isNullOrBlank() || it.hasBlob }) {
                        error = "资源没有可预览的内容。"
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isCurrentMcpResourceReadRequest(request, selectedUri, readRequestRevision)) {
                    error = failure.message?.take(180)?.let { "读取资源失败：$it" } ?: "读取资源失败，请稍后重试。"
                }
            } finally {
                if (isCurrentMcpResourceReadRequest(request, selectedUri, readRequestRevision)) {
                    resourceLoading = false
                }
            }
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
                TextButton(enabled = canRefreshMcpCatalog(catalogLoading), onClick = { reloadAttempt++ }) {
                    Text(if (catalogLoading) "正在刷新资源…" else "刷新资源和模板")
                }
                when {
                    catalogLoading && resources == null -> Text("正在读取资源…")
                    !catalogLoading && resources?.isEmpty() == true && templates?.isEmpty() != false -> Text("服务器没有公开可读资源或资源模板。")
                    resources != null -> resources.orEmpty().forEach { resource ->
                        Card(Modifier.fillMaxWidth().clickable {
                            readResource(resource.uri)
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
                if (shouldOfferMcpBrowserRetry(catalogLoading, resources != null, error)) {
                    TextButton(enabled = !catalogLoading, onClick = { reloadAttempt++ }) { Text("重试读取资源列表") }
                }
                if (onListResourceTemplates != null) {
                    Text("资源模板", style = MaterialTheme.typography.titleSmall)
                    when {
                        catalogLoading && templates == null -> Text("正在读取资源模板…")
                        templates?.isEmpty() == true -> Text("服务器没有公开资源模板。", style = MaterialTheme.typography.bodySmall)
                        templates != null -> templates.orEmpty().forEach { template ->
                            Card(Modifier.fillMaxWidth().clickable {
                                readRequestRevision++
                                selectedTemplate = template
                                selectedUri = null
                                contents = null
                                copiedResourceUri = null
                                copiedImageResourceUri = null
                                resourceLoading = false
                                error = null
                                uriDraft = template.uriTemplate
                            }) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(template.name, style = MaterialTheme.typography.titleSmall)
                                    Text(template.uriTemplate, style = MaterialTheme.typography.bodySmall)
                                    template.description.takeIf(String::isNotBlank)?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                    template.mimeType?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    templateError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        TextButton(enabled = !catalogLoading, onClick = { reloadAttempt++ }) { Text("重试读取资源模板") }
                    }
                }
                selectedTemplate?.let { template ->
                    Text("读取资源模板：${template.name}", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(
                    value = uriDraft,
                    onValueChange = { uriDraft = it },
                    label = { Text("资源 URI") },
                    supportingText = {
                        Text(
                            if (selectedTemplate == null) "可输入服务器提供的资源 URI，也可从上方列表选择。"
                            else "将模板变量替换为实际值后再读取。",
                        )
                    },
                    singleLine = true,
                    enabled = !resourceLoading,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = selectedTemplate?.let { "资源模板 URI，${it.name}" } ?: "MCP 资源 URI"
                    },
                )
                Button(
                    enabled = canReadMcpResourceUri(uriDraft, resourceLoading, selectedTemplate != null),
                    onClick = { readResource(uriDraft.trim()) },
                    modifier = Modifier.semantics { contentDescription = "读取填写的 MCP 资源 URI" },
                ) { Text("读取资源 URI") }
                if (resourceLoading && contents == null && selectedUri != null) Text("正在读取资源内容…")
                if (selectedUri != null && contents != null) {
                    Text("预览：$selectedUri", style = MaterialTheme.typography.titleSmall)
                    val copyText = mcpResourceTextForDraft(contents.orEmpty())
                    if (copyText != null) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(copyText))
                                copiedResourceUri = selectedUri
                            },
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        ) {
                            Text(if (copiedResourceUri == selectedUri) "已复制文本" else "复制文本")
                        }
                        if (onUseText != null) {
                            TextButton(
                                onClick = {
                                    onUseText(copyText)
                                    insertedResourceUri = selectedUri
                                },
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Text(if (insertedResourceUri == selectedUri) "已插入草稿" else "插入到聊天")
                            }
                        }
                    }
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
                        if (content.hasBlob) {
                            val imageDataUri = content.rasterImageDataUri()
                            if (imageDataUri != null) {
                                val chatImage = remember(imageDataUri) { mcpResourceImageForChat(content) }
                                TextButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(imageDataUri))
                                        copiedImageResourceUri = content.uri
                                    },
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                ) {
                                    Text(if (copiedImageResourceUri == content.uri) "已复制图片数据 URI" else "复制图片数据 URI")
                                }
                                if (chatImage != null && onUseImage != null) {
                                    TextButton(
                                        onClick = {
                                            onUseImage(chatImage)
                                            insertedResourceUri = content.uri
                                        },
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    ) {
                                        Text(if (insertedResourceUri == content.uri) "已插入图片" else "插入图片到聊天")
                                    }
                                }
                            } else {
                                Text(
                                    if (content.blobTooLarge) "二进制资源超过安全复制上限，未保留其内容。"
                                    else "二进制资源可用；当前仅支持复制有大小限制的 PNG、JPEG、GIF、WebP、AVIF 或 BMP 图片。",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                if (shouldOfferMcpResourceReadRetry(resourceLoading, selectedUri, contents != null, error)) {
                    TextButton(enabled = !resourceLoading, onClick = { selectedUri?.let(::readResource) }) {
                        Text("重试读取资源")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

private const val MAX_RESOURCE_PREVIEW_CHARACTERS = 64 * 1024
