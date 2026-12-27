package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.MessageNode
import me.rerere.rikkahub.shared.core.chat.ConversationRepository
import me.rerere.rikkahub.shared.core.chat.ConversationSnapshotStore
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.StreamingChatSession
import me.rerere.rikkahub.shared.core.provider.ChatStreamTransport
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleChatTransport
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleRequest
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleStreamingProvider
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleProfile
import me.rerere.rikkahub.shared.core.provider.ProviderProfileCatalog
import me.rerere.rikkahub.shared.core.provider.ProviderProfileRepository
import me.rerere.rikkahub.shared.core.provider.ProviderProfileStore
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.RikkaHubAppleTheme
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
@Composable
fun RikkaHubAppleRoot(
    credentialVault: CredentialVault,
    providerProfileStore: ProviderProfileStore,
    conversationSnapshotStore: ConversationSnapshotStore,
) {
    var darkThemeOverride by remember { mutableStateOf<Boolean?>(null) }
    val profileRepository = remember(providerProfileStore) { ProviderProfileRepository(providerProfileStore) }
    val conversationRepository = remember(conversationSnapshotStore) { ConversationRepository(conversationSnapshotStore) }
    val profileLoad = remember(profileRepository) { runCatching(profileRepository::load) }
    var catalog by remember(profileLoad) { mutableStateOf(profileLoad.getOrElse { ProviderProfileCatalog() }) }
    val activeProfileId = catalog.activeProfileId
    val profile = catalog.profiles.firstOrNull { it.id == activeProfileId }
    val conversationLoad = remember(conversationRepository) { runCatching { conversationRepository.load("primary") } }
    val initialConversation = remember(conversationLoad) {
        conversationLoad.getOrNull() ?: ChatConversation(
            id = "primary",
            assistantId = "default",
            createdAtEpochMillis = Clock.System.now().toEpochMilliseconds(),
        )
    }
    val client = remember { me.rerere.rikkahub.shared.core.provider.createPlatformChatHttpClient() }
    DisposableEffect(client) { onDispose { client.close() } }
    val scope = rememberCoroutineScope()
    val transport = remember(credentialVault, client) { createTransport({ catalog }, credentialVault, client) }
    val session = remember(initialConversation, transport) { StreamingChatSession(initialConversation, scope, transport) }
    LaunchedEffect(session, profile) {
        session.updateConfig(profile?.toConversationConfig() ?: initialConversation.config)
    }
    val snapshot by session.snapshot.collectAsState()
    val selectProfile: (String?) -> Boolean = { id ->
        if (!snapshot.isGenerating && !profileLoad.isFailure) {
            val next = catalog.copy(activeProfileId = id)
            if (profileRepository.save(next)) {
                catalog = next
                session.updateConfig(next.profiles.firstOrNull { it.id == id }?.toConversationConfig() ?: initialConversation.config)
                true
            } else false
        } else false
    }
    val saveCatalog: (ProviderProfileCatalog) -> Unit = { next ->
        catalog = next
        session.updateConfig(next.profiles.firstOrNull { it.id == next.activeProfileId }?.toConversationConfig() ?: initialConversation.config)
    }

    var persistenceFailed by remember(conversationRepository) { mutableStateOf(false) }
    LaunchedEffect(session, conversationRepository, conversationLoad.isSuccess) {
        if (conversationLoad.isSuccess) {
            session.snapshot.map { it.conversation }.distinctUntilChanged().collectLatest { conversation ->
                delay(250)
                persistenceFailed = !withContext(Dispatchers.Default) { conversationRepository.save(conversation) }
            }
        }
    }

    RikkaHubAppleTheme(darkTheme = darkThemeOverride ?: isSystemInDarkTheme()) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(insets).padding(16.dp)) {
                val wide = maxWidth >= 840.dp
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxSize()) {
                        Column(
                            Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Header(
                                darkTheme = darkThemeOverride ?: isSystemInDarkTheme(),
                                onToggle = { darkThemeOverride = it },
                            )
                            ProviderPanel(catalog, activeProfileId, profileRepository, credentialVault, client, profileLoad.isFailure, !snapshot.isGenerating && !profileLoad.isFailure, onSelect = selectProfile, onSaved = saveCatalog)
                        }
                        ChatPanel(Modifier.weight(1f).fillMaxHeight(), profile, snapshot, session, conversationLoad.isFailure, persistenceFailed)
                    }
                } else {
                    var providerPanelOpen by remember { mutableStateOf(profile == null) }
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Header(darkThemeOverride ?: isSystemInDarkTheme(), { darkThemeOverride = it }, Modifier.weight(1f))
                            TextButton(onClick = { providerPanelOpen = !providerPanelOpen }) {
                                Text(if (providerPanelOpen) "收起提供方" else "提供方")
                            }
                        }
                        if (providerPanelOpen) {
                            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                                ProviderPanel(catalog, activeProfileId, profileRepository, credentialVault, client, profileLoad.isFailure, !snapshot.isGenerating && !profileLoad.isFailure, onSelect = selectProfile, onSaved = saveCatalog)
                            }
                        }
                        ChatPanel(Modifier.weight(1f).fillMaxWidth(), profile, snapshot, session, conversationLoad.isFailure, persistenceFailed)
                    }
                }
            }
        }
    }
}

private fun createTransport(
    profileCatalog: () -> ProviderProfileCatalog,
    credentialVault: CredentialVault,
    client: HttpClient,
): ChatStreamTransport {
    val provider = OpenAiCompatibleStreamingProvider(client)
    return OpenAiCompatibleChatTransport(provider) { conversation, messages ->
        val catalog = profileCatalog()
        val selectedId = conversation.config?.providerId ?: catalog.activeProfileId
        val selected = catalog.profiles.firstOrNull { it.id == selectedId }
            ?: throw IllegalStateException("Select a provider and model before sending a message.")
        OpenAiCompatibleRequest(
            baseUrl = selected.baseUrl,
            apiKey = credentialVault.getSecret(selected.id, "apiKey"),
            model = selected.modelId,
            messages = messages,
            includeUsage = true,
            headers = selected.customHeaderNames.mapNotNull { name ->
                credentialVault.getSecret(selected.id, "header:$name")?.let { value -> name to value }
            }.toMap(),
        )
    }
}

private fun OpenAiCompatibleProfile.toConversationConfig() =
    ConversationConfig(providerId = id, modelId = modelId, modelNameSnapshot = modelId)

@Composable
private fun Header(darkTheme: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("RikkaHub", style = MaterialTheme.typography.headlineMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("3.4.1 · Apple", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { onToggle(!darkTheme) }) { Text(if (darkTheme) "深色" else "浅色") }
        }
    }
}

@Composable
private fun ProviderPanel(
    catalog: ProviderProfileCatalog,
    activeId: String?,
    repository: ProviderProfileRepository,
    vault: CredentialVault,
    client: HttpClient,
    loadFailed: Boolean,
    interactionEnabled: Boolean,
    onSelect: (String?) -> Boolean,
    onSaved: (ProviderProfileCatalog) -> Unit,
) {
    val selected = catalog.profiles.firstOrNull { it.id == activeId }
    var name by remember(selected?.id) { mutableStateOf(selected?.name.orEmpty()) }
    var baseUrl by remember(selected?.id) { mutableStateOf(selected?.baseUrl.orEmpty()) }
    var modelId by remember(selected?.id) { mutableStateOf(selected?.modelId.orEmpty()) }
    var apiKey by remember(selected?.id) { mutableStateOf("") }
    var configuredKey by remember(selected?.id) { mutableStateOf(selected?.let { vault.getSecret(it.id, "apiKey") != null } == true) }
    var status by remember { mutableStateOf<String?>(if (loadFailed) "提供方配置无法读取；请先检查本地设置文件。" else null) }

    CardGroup(title = { Text("模型提供方") }) {
        catalog.profiles.forEach { item ->
            item(
                onClick = if (interactionEnabled) ({ if (!onSelect(item.id)) status = "提供方切换未保存。" }) else null,
                supportingContent = { Text("${item.baseUrl} · ${item.modelId}") },
                trailingContent = { if (item.id == activeId) Text("使用中") },
                headlineContent = { Text(item.name) },
            )
        }
        item(onClick = if (interactionEnabled) ({ if (!onSelect(null)) status = "无法创建提供方配置。" }) else null, headlineContent = { Text("＋ 添加提供方") })
        formItem(headlineContent = { Text(if (selected == null) "添加 OpenAI Compatible 提供方" else "编辑当前提供方") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    baseUrl, { baseUrl = it }, label = { Text("Base URL") }, singleLine = true,
                    supportingText = { Text("HTTPS 或你自行配置的局域网 HTTP 服务") }, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                if (selected != null && selected.baseUrl == baseUrl.trim() && apiKey.isEmpty()) {
                    androidx.compose.runtime.key(selected, configuredKey) {
                        ModelPicker(client, vault, selected, interactionEnabled) { modelId = it }
                    }
                }
                OutlinedTextField(modelId, { modelId = it }, label = { Text("模型 ID") }, singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    apiKey, { apiKey = it }, label = { Text("API Key") }, singleLine = true,
                    supportingText = { Text(if (configuredKey) "已存入 Keychain；留空保留现有密钥" else "密钥仅写入 Apple Keychain") },
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled && !loadFailed,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = interactionEnabled && !loadFailed && name.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank(),
                        onClick = {
                            if (selected != null && baseUrl.trim() != selected.baseUrl &&
                                (configuredKey || selected.customHeaderNames.isNotEmpty())) {
                                status = "为保护现有密钥，请为新地址添加独立提供方。"
                                return@Button
                            }
                            val id = selected?.id ?: Uuid.random().toString()
                            val previousSecret = if (apiKey.isNotBlank()) vault.getSecret(id, "apiKey") else null
                            if (apiKey.isNotBlank() && !vault.setSecret(id, "apiKey", apiKey)) {
                                status = "Keychain 保存失败，设置未提交。"
                                return@Button
                            }
                            val next = catalog.copy(
                                profiles = catalog.profiles.filterNot { it.id == id } +
                                    OpenAiCompatibleProfile(id, name.trim(), baseUrl.trim(), modelId.trim(), selected?.customHeaderNames.orEmpty()),
                                activeProfileId = id,
                            )
                            if (repository.save(next)) {
                                onSaved(next)
                                configuredKey = configuredKey || apiKey.isNotBlank()
                                apiKey = ""
                                status = "提供方已保存并启用。"
                            } else {
                                if (apiKey.isNotBlank()) {
                                    if (previousSecret == null) vault.removeSecret(id, "apiKey")
                                    else vault.setSecret(id, "apiKey", previousSecret)
                                }
                                status = "提供方设置无效或无法写入设备。"
                            }
                        },
                    ) { Text("保存并使用") }
                    if (selected != null && configuredKey) {
                        TextButton(onClick = {
                            if (vault.removeSecret(selected.id, "apiKey")) {
                                configuredKey = false
                                status = "密钥已从 Keychain 删除。"
                            } else status = "Keychain 删除失败。"
                        }, enabled = interactionEnabled) { Text("删除密钥") }
                    }
                }
                status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

@Composable
private fun ChatPanel(
    modifier: Modifier,
    profile: OpenAiCompatibleProfile?,
    snapshot: me.rerere.rikkahub.shared.core.chat.ChatSessionSnapshot,
    session: StreamingChatSession,
    conversationLoadFailed: Boolean,
    persistenceFailed: Boolean,
) {
    var draft by remember { mutableStateOf("") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(snapshot.conversation.title.ifBlank { "新对话" }, style = MaterialTheme.typography.titleLarge)
                Text(profile?.let { "${it.name} · ${it.modelId}" } ?: "请先配置模型提供方", style = MaterialTheme.typography.labelMedium)
            }
            if (snapshot.isGenerating) {
                CircularProgressIndicator()
                TextButton(onClick = session::stop) { Text("停止") }
            } else if (snapshot.conversation.selectedMessages.lastOrNull()?.role == me.rerere.rikkahub.shared.core.chat.ChatRole.ASSISTANT) {
                TextButton(onClick = { session.regenerateLastAnswer() }) { Text("重新生成") }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (snapshot.conversation.selectedMessages.isEmpty()) {
                item { Text("通过已配置的模型提供方发送真实 API 请求。", modifier = Modifier.padding(16.dp)) }
            }
            items(snapshot.conversation.nodes, key = MessageNode::id) { node ->
                val message = node.selected
                if (message != null) {
                    MessageCard(message)
                    if (node.alternatives.size > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                            TextButton(
                                enabled = !snapshot.isGenerating && node.selectedIndex > 0,
                                onClick = { session.selectBranch(node.id, node.selectedIndex - 1) },
                            ) { Text("‹") }
                            Text("${node.selectedIndex + 1}/${node.alternatives.size}", style = MaterialTheme.typography.labelMedium)
                            TextButton(
                                enabled = !snapshot.isGenerating && node.selectedIndex < node.alternatives.lastIndex,
                                onClick = { session.selectBranch(node.id, node.selectedIndex + 1) },
                            ) { Text("›") }
                        }
                    }
                }
            }
        }
        if (conversationLoadFailed) Text("本地会话文件无法读取，发送已停用以保护现有数据。", color = MaterialTheme.colorScheme.error)
        if (persistenceFailed) Text("会话保存失败；请检查设备剩余空间后重试。", color = MaterialTheme.colorScheme.error)
        snapshot.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it }, label = { Text("消息") },
                modifier = Modifier.weight(1f), maxLines = 5, enabled = !snapshot.isGenerating,
            )
            Button(
                enabled = !snapshot.isGenerating && !conversationLoadFailed && profile != null && draft.isNotBlank(),
                onClick = { session.send(listOf(ChatPart.Text(draft.trim()))); draft = "" },
            ) { Text("发送") }
        }
    }
}

@Composable
private fun MessageCard(message: ChatMessage) {
    Surface(
        color = if (message.role == me.rerere.rikkahub.shared.core.chat.ChatRole.USER) {
            MaterialTheme.colorScheme.secondaryContainer
        } else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (message.role == me.rerere.rikkahub.shared.core.chat.ChatRole.USER) "你" else "RikkaHub", style = MaterialTheme.typography.labelMedium)
            message.parts.forEach { part ->
                when (part) {
                    is ChatPart.Text -> StreamingMessageText(part.text)
                    is ChatPart.Reasoning -> Column {
                        Text("推理", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        SelectionContainer { Text(part.text) }
                    }
                    is ChatPart.Image -> Text("图片附件：${part.uri}")
                    is ChatPart.Document -> Text("文件附件：${part.fileName}")
                    is ChatPart.Audio -> Text("音频附件：${part.uri}")
                    is ChatPart.Video -> Text("视频附件：${part.uri}")
                    is ChatPart.Tool -> Text("工具调用：${part.name}")
                }
            }
            message.usage?.let { Text("Tokens ${it.promptTokens} + ${it.completionTokens}", style = MaterialTheme.typography.labelSmall) }
        }
    }
}
