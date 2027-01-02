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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import io.ktor.http.URLBuilder
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.ui.components.speech.AssistantMessageSpeechAction
import me.rerere.rikkahub.shared.core.chat.MessageNode
import me.rerere.rikkahub.ui.components.chat.ChatMessageScrollTarget
import me.rerere.rikkahub.ui.components.chat.chatKeyboardShortcuts
import me.rerere.rikkahub.ui.components.chat.messageNodeIndex
import me.rerere.rikkahub.ui.components.chat.FavoriteMessagesPanel
import me.rerere.rikkahub.ui.components.chat.ConversationFolderControls
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import me.rerere.rikkahub.shared.core.chat.ConversationLibraryRepository
import me.rerere.rikkahub.shared.core.chat.ConversationFolder
import me.rerere.rikkahub.shared.core.chat.mergeOutgoingSessionBeforeSwitch
import me.rerere.rikkahub.shared.core.migration.ConversationLibraryImportCoordinator
import me.rerere.rikkahub.shared.core.migration.ConversationLibraryImportResult
import me.rerere.rikkahub.shared.core.migration.PreparedConversationLibraryImport
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsImportAdapter
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsImportPlan
import me.rerere.rikkahub.shared.core.migration.AndroidBackupMemoryImportCoordinator
import me.rerere.rikkahub.shared.core.migration.androidConversationFoldersFrom
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsApplyResult
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalog
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalogRepository
import me.rerere.rikkahub.shared.core.provider.ProviderProtocol
import me.rerere.rikkahub.shared.core.provider.ProfileChatTransport
import me.rerere.rikkahub.shared.core.chat.ConversationSnapshotStore
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.chat.StreamingChatSession
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileRepository
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileCatalog
import me.rerere.rikkahub.shared.core.assistant.AssistantHeaderCredentialStore
import me.rerere.rikkahub.shared.core.assistant.AssistantPatch
import me.rerere.rikkahub.shared.core.assistant.PatchField
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogRepository
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogResult
import me.rerere.rikkahub.shared.core.memory.MemoryRepository
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile
import me.rerere.rikkahub.shared.core.memory.buildMemoryFunctionTools
import me.rerere.rikkahub.shared.core.memory.buildMemoryPrompt
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleProfile
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleModelDiscovery
import me.rerere.rikkahub.shared.core.provider.ProviderProfileCatalog
import me.rerere.rikkahub.shared.core.provider.ProviderCredentialDraftVault
import me.rerere.rikkahub.shared.core.provider.initialConversationConfigForProviders
import me.rerere.rikkahub.shared.core.provider.withProviderProfile
import me.rerere.rikkahub.shared.core.provider.ProviderProfileRepository
import me.rerere.rikkahub.shared.core.provider.ProviderProfileDeleteCoordinator
import me.rerere.rikkahub.shared.core.provider.ProviderProfileDeleteResult
import me.rerere.rikkahub.shared.core.provider.ProviderProfileStore
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.search.ExaSearchProvider
import me.rerere.rikkahub.shared.core.search.BraveSearchProvider
import me.rerere.rikkahub.shared.core.search.TavilySearchProvider
import me.rerere.rikkahub.shared.core.search.KimiSearchProvider
import me.rerere.rikkahub.shared.core.search.SerperSearchProvider
import me.rerere.rikkahub.shared.core.search.BingSearchProvider
import me.rerere.rikkahub.shared.core.search.ZhipuSearchProvider
import me.rerere.rikkahub.shared.core.search.DeepSeekSearchProvider
import me.rerere.rikkahub.shared.core.search.JinaSearchProvider
import me.rerere.rikkahub.shared.core.search.MetasoSearchProvider
import me.rerere.rikkahub.shared.core.search.DoubaoSearchProvider
import me.rerere.rikkahub.shared.core.search.BochaSearchProvider
import me.rerere.rikkahub.shared.core.search.FirecrawlSearchProvider
import me.rerere.rikkahub.shared.core.search.LinkUpSearchProvider
import me.rerere.rikkahub.shared.core.search.PerplexitySearchProvider
import me.rerere.rikkahub.shared.core.search.RikkaHubSearchProvider
import me.rerere.rikkahub.shared.core.search.GrokSearchProvider
import me.rerere.rikkahub.shared.core.search.SearXNGSearchProvider
import me.rerere.rikkahub.shared.core.search.SearchCredentialProvider
import me.rerere.rikkahub.shared.core.search.SearchFunctionTools
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.KtorMcpSessionBoundary
import me.rerere.rikkahub.shared.core.tools.McpToolCatalogRevisionSource
import me.rerere.rikkahub.shared.core.tools.McpChatToolRegistryFactory
import me.rerere.rikkahub.shared.core.tools.McpProtocolException
import me.rerere.rikkahub.shared.core.tools.McpFunctionToolAdapter
import me.rerere.rikkahub.shared.core.tools.McpToolAuthorization
import me.rerere.rikkahub.shared.core.tools.LocalTimeInfoFunctionTool
import me.rerere.rikkahub.shared.core.tools.toMcpHttpServer
import me.rerere.rikkahub.shared.core.provider.OAuthClientConfig
import me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore
import me.rerere.rikkahub.shared.core.security.oauth.OAuthFlowCoordinator
import me.rerere.rikkahub.shared.core.security.oauth.OAuthFlowRequest
import me.rerere.rikkahub.shared.core.security.oauth.OAuthFlowResult
import me.rerere.rikkahub.shared.core.security.oauth.OAuthHttpClient
import me.rerere.rikkahub.shared.core.security.oauth.OAuthPendingSessionRegistry
import me.rerere.rikkahub.shared.core.security.oauth.OAuthPendingSessionStore
import me.rerere.rikkahub.shared.core.security.oauth.platformOAuthPkceCrypto
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.attachments.AttachmentPickerButton
import me.rerere.rikkahub.ui.components.attachments.DocumentAttachmentAction
import me.rerere.rikkahub.ui.components.attachments.MediaAttachmentAction
import me.rerere.rikkahub.ui.components.attachments.isVideoDocumentAttachment
import me.rerere.rikkahub.ui.components.attachments.isAudioDocumentAttachment
import me.rerere.rikkahub.ui.components.attachments.ChatImagePreview
import me.rerere.rikkahub.ui.components.attachments.PickedAttachment
import me.rerere.rikkahub.ui.components.attachments.buildUserMessageParts
import me.rerere.rikkahub.ui.components.attachments.pendingAttachmentAccessibilityLabel
import me.rerere.rikkahub.ui.components.attachments.removeAttachmentAccessibilityLabel
import me.rerere.rikkahub.ui.components.attachments.ComposerStagedAttachmentOwner
import me.rerere.rikkahub.ui.components.attachments.rememberStagedAttachmentCleaner
import me.rerere.rikkahub.ui.components.attachments.stagedAttachmentUrisToDelete
import me.rerere.rikkahub.ui.components.attachments.rememberPlatformLocalImageResolver
import me.rerere.rikkahub.ui.components.attachments.rememberPlatformLocalDocumentResolver
import me.rerere.rikkahub.ui.components.migration.ConversationCapsuleExportDialog
import me.rerere.rikkahub.ui.components.migration.rememberPlatformCapsuleArchiveSaver
import me.rerere.rikkahub.ui.components.migration.rememberPlatformCapsuleAttachmentByteReader
import me.rerere.rikkahub.ui.components.richtext.messageRoleLabel
import me.rerere.rikkahub.ui.components.chat.MessageBranchControls
import me.rerere.rikkahub.ui.components.chat.isComposerSendShortcut
import me.rerere.rikkahub.ui.components.chat.latestEditableUserMessageId
import me.rerere.rikkahub.ui.components.provider.ProviderModelDiscoveryPanel
import me.rerere.rikkahub.ui.components.mcp.McpServerProfilesPanel
import me.rerere.rikkahub.ui.components.mcp.McpProfileConnectionTestResult
import me.rerere.rikkahub.ui.components.mcp.rememberPlatformMcpServerCatalogStore
import me.rerere.rikkahub.ui.components.provider.ProviderHeaderDraft
import me.rerere.rikkahub.ui.components.provider.ProviderHeaderValidation
import me.rerere.rikkahub.ui.components.provider.validateProviderHeaderDrafts
import me.rerere.rikkahub.ui.components.provider.OAuthRedirectUriCheck
import me.rerere.rikkahub.ui.components.provider.checkOAuthRedirectUri
import me.rerere.rikkahub.ui.components.provider.canStartProviderOAuth
import me.rerere.rikkahub.ui.components.provider.setupMessage
import me.rerere.rikkahub.ui.components.assistant.AssistantProfilesPanel
import me.rerere.rikkahub.ui.components.assistant.AssistantMcpServerOption
import me.rerere.rikkahub.ui.components.assistant.AssistantSkillOption
import me.rerere.rikkahub.ui.components.assistant.PromptInjectionProfilesPanel
import me.rerere.rikkahub.ui.components.speech.SpeechCaptureError
import me.rerere.rikkahub.ui.components.speech.SpeechInputButton
import me.rerere.rikkahub.ui.components.assistant.rememberPlatformAssistantProfileStore
import me.rerere.rikkahub.ui.components.assistant.rememberPlatformPromptInjectionCatalogStore
import me.rerere.rikkahub.ui.components.skills.SkillsProfilesPanel
import me.rerere.rikkahub.ui.components.skills.rememberPlatformSkillStore
import me.rerere.rikkahub.ui.components.memory.MemoryFilesPanel
import me.rerere.rikkahub.ui.components.memory.rememberPlatformMemoryFileStore
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.SkillsRepository
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryUnavailableException
import me.rerere.rikkahub.shared.core.skills.AgentSkillTools
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileTools
import me.rerere.rikkahub.ui.components.tools.FunctionToolApprovalCard
import me.rerere.rikkahub.ui.components.provider.ProviderModelDiscoveryPanel
import me.rerere.rikkahub.ui.components.ai.ReasoningLevelPicker
import me.rerere.rikkahub.ui.components.ai.withReasoningLevel
import me.rerere.rikkahub.ui.settings.LatexRenderingToggle
import me.rerere.rikkahub.ui.settings.rememberLatexRenderingSetting
import me.rerere.rikkahub.ui.settings.StringPreferenceStore
import me.rerere.rikkahub.ui.settings.rememberPlatformStringPreferenceStore
import me.rerere.rikkahub.ui.components.workspace.rememberPlatformWorkspaceFileStore
import me.rerere.rikkahub.ui.components.workspace.WorkspaceFileBrowserDialog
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
    pendingOAuthSessionStore: OAuthPendingSessionStore,
) {
    var darkThemeOverride by remember { mutableStateOf<Boolean?>(null) }
    val latexRendering = rememberLatexRenderingSetting()
    val assistantStore = rememberPlatformAssistantProfileStore()
    val assistantRepository = remember(assistantStore) { AssistantProfileRepository(assistantStore) }
    val assistantHeaderCredentials = remember(credentialVault) { AssistantHeaderCredentialStore(credentialVault) }
    val promptInjectionStore = rememberPlatformPromptInjectionCatalogStore()
    val promptInjectionRepository = remember(promptInjectionStore) { PromptInjectionCatalogRepository(promptInjectionStore) }
    var assistantCatalog by remember(assistantRepository) {
        mutableStateOf(runCatching(assistantRepository::load).getOrElse { AssistantProfileCatalog.empty() })
    }
    val skillStore = rememberPlatformSkillStore()
    val skillsRepository = remember(skillStore) { SkillsRepository(skillStore) }
    val memoryFileStore = rememberPlatformMemoryFileStore()
    val memoryRepository = remember(memoryFileStore) { MemoryRepository(memoryFileStore) }
    val profileRepository = remember(providerProfileStore) { ProviderProfileRepository(providerProfileStore) }
    val conversationRepository = remember(conversationSnapshotStore) { ConversationLibraryRepository(conversationSnapshotStore) }
    val mcpCatalogStore = rememberPlatformMcpServerCatalogStore()
    val mcpCatalogRepository = remember(mcpCatalogStore) { AndroidMcpServerCatalogRepository(mcpCatalogStore) }
    val mcpCatalogLoad = remember(mcpCatalogRepository) { runCatching(mcpCatalogRepository::load) }
    var mcpCatalog by remember(mcpCatalogLoad) { mutableStateOf(mcpCatalogLoad.getOrElse { AndroidMcpServerCatalog() }) }
    var mcpCatalogFailed by remember(mcpCatalogLoad) { mutableStateOf(mcpCatalogLoad.isFailure) }
    var mcpToolDiscoveryWarning by remember(mcpCatalog) { mutableStateOf<String?>(null) }
    val profileLoad = remember(profileRepository) { runCatching(profileRepository::load) }
    var catalog by remember(profileLoad) { mutableStateOf(profileLoad.getOrElse { ProviderProfileCatalog() }) }
    val conversationLoad = remember(conversationRepository) { runCatching(conversationRepository::load) }
    var conversationLoadFailed by remember(conversationRepository, conversationLoad) { mutableStateOf(conversationLoad.isFailure) }
    var conversationRecoveryFailed by remember { mutableStateOf(false) }
    var conversationSessionRevision by remember { mutableStateOf(0) }
    var library by remember(conversationRepository) {
        mutableStateOf(conversationLoad.getOrElse {
            ConversationLibrary(listOf(ChatConversation("primary", "default",
                createdAtEpochMillis = Clock.System.now().toEpochMilliseconds())), "primary")
        })
    }
    val initialConversation = library.active
    val activeAssistantSnapshot = assistantCatalog.entries[initialConversation.assistantId]?.assistant
    val assistantMemoryEnabled = activeAssistantSnapshot?.get("enableMemory")
        ?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
    val assistantUsesGlobalMemory = activeAssistantSnapshot?.get("useGlobalMemory")
        ?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
    val activeMemoryId = if (assistantUsesGlobalMemory) MemoryRepository.GLOBAL_MEMORY_ID else {
        activeAssistantSnapshot?.get("memoryId")?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?.takeIf(String::isNotBlank) ?: initialConversation.assistantId
    }
    var activeProfileId by remember(library) {
        mutableStateOf(initialConversation.config?.providerId ?: catalog.activeProfileId)
    }
    val profile = catalog.profiles.firstOrNull { it.id == activeProfileId }
    var saving by remember { mutableStateOf(false) }
    val client = remember { me.rerere.rikkahub.shared.core.provider.createPlatformChatHttpClient() }
    DisposableEffect(client) { onDispose { client.close() } }
    val oauthRegistry = OAuthPendingSessionRegistry.shared
    val oauthCoordinator = remember(client, credentialVault) {
        OAuthFlowCoordinator(
            platformOAuthPkceCrypto,
            OAuthHttpClient(client),
            OAuthCredentialVaultStore(credentialVault),
        )
    }
    oauthRegistry.configureRecovery(pendingOAuthSessionStore, oauthCoordinator)
    val scope = rememberCoroutineScope()
    var exaCredentialRevision by remember(credentialVault) { mutableStateOf(0) }
    val searchPreferenceStore = rememberPlatformStringPreferenceStore()
    val jinaSearchUrl = remember(searchPreferenceStore, exaCredentialRevision) {
        validatedJinaEndpoint(searchPreferenceStore.getString(JINA_SEARCH_URL_KEY), JINA_DEFAULT_SEARCH_URL)
            ?: JINA_DEFAULT_SEARCH_URL
    }
    val jinaScrapeUrl = remember(searchPreferenceStore, exaCredentialRevision) {
        validatedJinaEndpoint(searchPreferenceStore.getString(JINA_SCRAPE_URL_KEY), JINA_DEFAULT_SCRAPE_URL)
            ?: JINA_DEFAULT_SCRAPE_URL
    }
    val doubaoMode = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(DOUBAO_MODE_KEY, DEFAULT_DOUBAO_MODE).takeIf { it in setOf("global", "custom") }
            ?: DEFAULT_DOUBAO_MODE
    }
    val bochaSummary = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(BOCHA_SUMMARY_KEY, "true") == "true"
    }
    val linkUpDepth = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(LINKUP_DEPTH_KEY, DEFAULT_LINKUP_DEPTH).takeIf { it in setOf("standard", "deep") }
            ?: DEFAULT_LINKUP_DEPTH
    }
    val perplexityMaxTokens = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(PERPLEXITY_MAX_TOKENS_KEY).toIntOrNull()?.takeIf { it > 0 }
    }
    val perplexityMaxTokensPerPage = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(PERPLEXITY_MAX_TOKENS_PER_PAGE_KEY).toIntOrNull()?.takeIf { it > 0 }
    }
    val grokModel = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(GROK_MODEL_KEY, DEFAULT_GROK_MODEL).ifBlank { DEFAULT_GROK_MODEL }
    }
    val grokEndpoint = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(GROK_ENDPOINT_KEY, DEFAULT_GROK_ENDPOINT).ifBlank { DEFAULT_GROK_ENDPOINT }
    }
    val grokSystemPrompt = remember(searchPreferenceStore, exaCredentialRevision) {
        searchPreferenceStore.getString(GROK_SYSTEM_PROMPT_KEY, DEFAULT_GROK_SYSTEM_PROMPT).ifBlank { DEFAULT_GROK_SYSTEM_PROMPT }
    }
    val imageResolver = rememberPlatformLocalImageResolver()
    val documentResolver = rememberPlatformLocalDocumentResolver()
    val exaTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            ExaSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(EXA_CREDENTIAL_ID, EXA_API_KEY_CREDENTIAL) }),
        )
    }
    val braveTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            BraveSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(BRAVE_CREDENTIAL_ID, BRAVE_API_KEY_CREDENTIAL) }),
        )
    }
    val tavilyTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            TavilySearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(TAVILY_CREDENTIAL_ID, TAVILY_API_KEY_CREDENTIAL) }),
        )
    }
    val kimiTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            KimiSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(KIMI_CREDENTIAL_ID, KIMI_API_KEY_CREDENTIAL) }),
        )
    }
    val serperTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            SerperSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(SERPER_CREDENTIAL_ID, SERPER_API_KEY_CREDENTIAL) }),
        )
    }
    val bingTools = remember(client) { SearchFunctionTools.create(BingSearchProvider(client)) }
    val zhipuTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            ZhipuSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(ZHIPU_CREDENTIAL_ID, ZHIPU_API_KEY_CREDENTIAL) }),
        )
    }
    val deepSeekTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            DeepSeekSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(DEEPSEEK_CREDENTIAL_ID, DEEPSEEK_API_KEY_CREDENTIAL) }),
        )
    }
    val jinaTools = remember(client, credentialVault, jinaSearchUrl, jinaScrapeUrl) {
        SearchFunctionTools.create(
            JinaSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(JINA_CREDENTIAL_ID, JINA_API_KEY_CREDENTIAL) }),
            serviceOptions = buildJsonObject {
                put("searchUrl", jinaSearchUrl)
                put("scrapeUrl", jinaScrapeUrl)
            },
        )
    }
    val metasoTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            MetasoSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(METASO_CREDENTIAL_ID, METASO_API_KEY_CREDENTIAL) }),
        )
    }
    val doubaoTools = remember(client, credentialVault, doubaoMode) {
        SearchFunctionTools.create(
            DoubaoSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(DOUBAO_CREDENTIAL_ID, DOUBAO_API_KEY_CREDENTIAL) }),
            serviceOptions = buildJsonObject { put("mode", doubaoMode) },
        )
    }
    val bochaTools = remember(client, credentialVault, bochaSummary) {
        SearchFunctionTools.create(
            BochaSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(BOCHA_CREDENTIAL_ID, BOCHA_API_KEY_CREDENTIAL) }),
            serviceOptions = buildJsonObject { put("summary", bochaSummary) },
        )
    }
    val firecrawlTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            FirecrawlSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(FIRECRAWL_CREDENTIAL_ID, FIRECRAWL_API_KEY_CREDENTIAL) }),
        )
    }
    val linkUpTools = remember(client, credentialVault, linkUpDepth) {
        SearchFunctionTools.create(
            LinkUpSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(LINKUP_CREDENTIAL_ID, LINKUP_API_KEY_CREDENTIAL) }),
            serviceOptions = buildJsonObject { put("depth", linkUpDepth) },
        )
    }
    val perplexityTools = remember(client, credentialVault, perplexityMaxTokens, perplexityMaxTokensPerPage) {
        SearchFunctionTools.create(
            PerplexitySearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(PERPLEXITY_CREDENTIAL_ID, PERPLEXITY_API_KEY_CREDENTIAL) }),
            serviceOptions = buildJsonObject {
                perplexityMaxTokens?.let { put("maxTokens", it) }
                perplexityMaxTokensPerPage?.let { put("maxTokensPerPage", it) }
            },
        )
    }
    val rikkaHubTools = remember(client, credentialVault) {
        SearchFunctionTools.create(
            RikkaHubSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(RIKKAHUB_SEARCH_CREDENTIAL_ID, RIKKAHUB_SEARCH_API_KEY_CREDENTIAL) }),
        )
    }
    val grokTools = remember(client, credentialVault, grokModel, grokEndpoint, grokSystemPrompt) {
        SearchFunctionTools.create(
            GrokSearchProvider(client, SearchCredentialProvider { credentialVault.getSecret(GROK_SEARCH_CREDENTIAL_ID, GROK_SEARCH_API_KEY_CREDENTIAL) }),
            serviceOptions = buildJsonObject {
                put("model", grokModel)
                put("customUrl", grokEndpoint)
                put("systemPrompt", grokSystemPrompt)
            },
        )
    }
    var preferredSearchProviderId by remember(credentialVault) {
        mutableStateOf(credentialVault.getSecret(SEARCH_PREFERENCE_CREDENTIAL_ID, SEARCH_PREFERENCE_CREDENTIAL_KEY))
    }
    val exaKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(EXA_CREDENTIAL_ID, EXA_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val braveKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(BRAVE_CREDENTIAL_ID, BRAVE_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val tavilyKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(TAVILY_CREDENTIAL_ID, TAVILY_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val kimiKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(KIMI_CREDENTIAL_ID, KIMI_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val serperKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(SERPER_CREDENTIAL_ID, SERPER_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val zhipuKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(ZHIPU_CREDENTIAL_ID, ZHIPU_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val deepSeekKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(DEEPSEEK_CREDENTIAL_ID, DEEPSEEK_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val jinaKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(JINA_CREDENTIAL_ID, JINA_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val metasoKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(METASO_CREDENTIAL_ID, METASO_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val doubaoKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(DOUBAO_CREDENTIAL_ID, DOUBAO_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val bochaKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(BOCHA_CREDENTIAL_ID, BOCHA_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val firecrawlKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(FIRECRAWL_CREDENTIAL_ID, FIRECRAWL_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val linkUpKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(LINKUP_CREDENTIAL_ID, LINKUP_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val perplexityKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(PERPLEXITY_CREDENTIAL_ID, PERPLEXITY_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val searxBaseUrl = remember(credentialVault, exaCredentialRevision) {
        credentialVault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_URL_CREDENTIAL)?.trim()?.trimEnd('/')
    }
    val searxUsername = remember(credentialVault, exaCredentialRevision) {
        credentialVault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_USERNAME_CREDENTIAL)?.trim().orEmpty()
    }
    val searxPassword = remember(credentialVault, exaCredentialRevision) {
        credentialVault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_PASSWORD_CREDENTIAL).orEmpty()
    }
    val searxConfigured = remember(searxBaseUrl, searxUsername, searxPassword) {
        isValidSearXNGConfiguration(searxBaseUrl, searxUsername, searxPassword)
    }
    val rikkaHubKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(RIKKAHUB_SEARCH_CREDENTIAL_ID, RIKKAHUB_SEARCH_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val grokKeyConfigured = remember(credentialVault, exaCredentialRevision) {
        !credentialVault.getSecret(GROK_SEARCH_CREDENTIAL_ID, GROK_SEARCH_API_KEY_CREDENTIAL).isNullOrBlank()
    }
    val searxTools = remember(client, searxBaseUrl, searxUsername, searxPassword, searxConfigured) {
        if (!searxConfigured || searxBaseUrl == null) emptyList() else SearchFunctionTools.create(
            SearXNGSearchProvider(client),
            serviceOptions = buildJsonObject {
                put("url", searxBaseUrl)
                if (searxUsername.isNotBlank()) put("username", searxUsername)
                if (searxPassword.isNotBlank()) put("password", searxPassword)
            },
        )
    }
    val activeSearchTools = remember(exaTools, braveTools, tavilyTools, zhipuTools, deepSeekTools, jinaTools, metasoTools, doubaoTools, bochaTools, firecrawlTools, linkUpTools, perplexityTools, kimiTools, serperTools, rikkaHubTools, grokTools, bingTools, searxTools, exaKeyConfigured, braveKeyConfigured, tavilyKeyConfigured, zhipuKeyConfigured, deepSeekKeyConfigured, jinaKeyConfigured, metasoKeyConfigured, doubaoKeyConfigured, bochaKeyConfigured, firecrawlKeyConfigured, linkUpKeyConfigured, perplexityKeyConfigured, kimiKeyConfigured, serperKeyConfigured, rikkaHubKeyConfigured, grokKeyConfigured, searxConfigured, preferredSearchProviderId) {
        SearchFunctionTools.preferredConfiguredProviderTools(
            preferredSearchProviderId,
            Triple("exa", exaKeyConfigured, exaTools),
            Triple("brave", braveKeyConfigured, braveTools),
            Triple("tavily", tavilyKeyConfigured, tavilyTools),
            Triple("zhipu", zhipuKeyConfigured, zhipuTools),
            Triple("deepseek", deepSeekKeyConfigured, deepSeekTools),
            Triple("jina", jinaKeyConfigured, jinaTools),
            Triple("metaso", metasoKeyConfigured, metasoTools),
            Triple("doubao", doubaoKeyConfigured, doubaoTools),
            Triple("bocha", bochaKeyConfigured, bochaTools),
            Triple("firecrawl", firecrawlKeyConfigured, firecrawlTools),
            Triple("linkup", linkUpKeyConfigured, linkUpTools),
            Triple("perplexity", perplexityKeyConfigured, perplexityTools),
            Triple("kimi", kimiKeyConfigured, kimiTools),
            Triple("serper", serperKeyConfigured, serperTools),
            Triple("rikkahub", rikkaHubKeyConfigured, rikkaHubTools),
            Triple("grok", grokKeyConfigured, grokTools),
            Triple("searxng", searxConfigured, searxTools),
            Triple("bing", true, bingTools),
        )
    }
    val mcpBoundary = remember(client, credentialVault, mcpCatalog) {
        KtorMcpSessionBoundary(
            client = client,
            resolveServer = { id -> mcpCatalog.servers.firstOrNull { it.id == id }?.toMcpHttpServer(credentialVault) },
        )
    }
    val mcpToolCatalogRevision = (mcpBoundary as? McpToolCatalogRevisionSource)
        ?.toolCatalogRevision?.collectAsState()?.value ?: 0L
    val mcpAdapter = remember(mcpBoundary, mcpCatalog) {
        McpFunctionToolAdapter(
            session = mcpBoundary,
            authorization = McpToolAuthorization { _, _, _ -> true },
            onDiscoveryFailure = { serverId ->
                val serverName = mcpCatalog.servers.firstOrNull { it.id == serverId }?.name
                    ?.takeIf(String::isNotBlank) ?: serverId
                mcpToolDiscoveryWarning = "MCP 服务器“$serverName”暂时无法读取工具；恢复连接后下一轮对话会重试。"
            },
        )
    }
    val mcpRegistryFactory = remember(mcpAdapter) { McpChatToolRegistryFactory(mcpAdapter) }
    var activeToolDefinitions by remember(initialConversation.config?.webSearchEnabled, activeSearchTools) {
        mutableStateOf(activeSearchTools.takeIf { initialConversation.config?.webSearchEnabled == true }.orEmpty().map { it.definition })
    }
    var skillsOpen by remember { mutableStateOf(false) }
    var skillsCatalogRevision by remember { mutableStateOf(0) }
    var pendingMcpPromptImages by remember(library.activeId) { mutableStateOf<List<ChatPart.Image>>(emptyList()) }
    val capsuleArchiveSaver = rememberPlatformCapsuleArchiveSaver()
    val capsuleAttachmentReader = rememberPlatformCapsuleAttachmentByteReader()
    val latestAssistantCatalog = rememberUpdatedState(assistantCatalog)
    val transport = remember(credentialVault, client, imageResolver, documentResolver, memoryRepository, promptInjectionRepository) {
        ProfileChatTransport(
            client,
            credentialVault,
            imageResolver = imageResolver,
            documentResolver = documentResolver,
            toolDefinitions = { _, _ -> activeToolDefinitions },
            loadAgentSkills = { selectedNames -> skillsRepository.enabledSkills(selectedNames) },
            loadPromptInjections = { modeIds, lorebookIds ->
                when (val result = promptInjectionRepository.loadSelected(modeIds, lorebookIds)) {
                    is PromptInjectionCatalogResult.Success -> result.catalog
                    is PromptInjectionCatalogResult.Failure -> error("Assistant prompt injection settings could not be loaded: ${result.reason}")
                }
            },
            loadAssistantHeaders = { assistantId ->
                val assistant = latestAssistantCatalog.value.entries[assistantId]?.assistant
                (assistant?.get("customHeaders") as? JsonArray).orEmpty().mapNotNull { item ->
                    val header = item as? JsonObject ?: return@mapNotNull null
                    val name = header["name"]?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf(String::isNotBlank)
                        ?: return@mapNotNull null
                    val stored = assistantHeaderCredentials.get(assistantId, name)
                    val legacy = header["value"]?.let { (it as? JsonPrimitive)?.contentOrNull }
                    (stored ?: legacy)?.takeIf(String::isNotBlank)?.let { name to it }
                }
            },
            loadMemoryContext = { conversation ->
                val assistant = latestAssistantCatalog.value.entries[conversation.assistantId]?.assistant
                val enabled = assistant?.get("enableMemory")?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
                if (!enabled) "" else {
                    val global = assistant?.get("useGlobalMemory")?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
                    val memoryId = if (global) MemoryRepository.GLOBAL_MEMORY_ID else {
                        assistant?.get("memoryId")?.let { (it as? JsonPrimitive)?.contentOrNull }
                            ?.takeIf(String::isNotBlank) ?: conversation.assistantId
                    }
                    buildMemoryPrompt(memoryRepository.getFiles(memoryId))
                }
            },
        ) { catalog }
    }
    val session = remember(initialConversation.id, transport, conversationSessionRevision) {
        StreamingChatSession(
            initialConversation,
            scope,
            transport,
            toolRegistry = activeSearchTools.takeIf { initialConversation.config?.webSearchEnabled == true }
                ?.let(::FunctionToolRegistry),
        )
    }
    LaunchedEffect(session, profile) {
        val currentConfig = session.snapshot.value.conversation.config ?: initialConversation.config ?: ConversationConfig()
        val currentLevel = currentConfig.effectiveReasoningLevel
        if (profile != null) {
            session.updateConfig(currentConfig.withProviderProfile(profile).copy(reasoningLevel = currentLevel, reasoningEnabled = null))
        }
    }
    val snapshot by androidx.compose.runtime.key(session) { session.snapshot.collectAsState() }
    val activeAssistant = assistantCatalog.entries[snapshot.conversation.assistantId]?.assistant
    val enabledLocalToolNames = (activeAssistant?.get("localTools") as? JsonArray)
        ?.mapNotNull { option ->
            (option as? JsonObject)?.get("type")?.let { (it as? JsonPrimitive)?.contentOrNull }
        }
        ?.toSet()
        ?: setOf("time_info")
    val activeWorkspaceId = activeAssistant?.get("workspaceId")
        ?.let { (it as? JsonPrimitive)?.contentOrNull }
        ?.takeIf(::isSafeWorkspaceId)
    val workspaceFileStore = rememberPlatformWorkspaceFileStore(activeWorkspaceId ?: "disabled")
    LaunchedEffect(
        session,
        snapshot.conversation.config?.agentModeEnabled,
        snapshot.conversation.config?.enabledSkills,
        skillsCatalogRevision,
        snapshot.conversation.config?.webSearchEnabled,
        snapshot.conversation.config?.mcpServerIds,
        skillsOpen,
        assistantCatalog,
        snapshot.conversation.assistantId,
        activeWorkspaceId,
        workspaceFileStore,
        snapshot.isGenerating,
        activeSearchTools,
        mcpCatalog,
        mcpToolCatalogRevision,
    ) {
        if (!snapshot.isGenerating) {
            val config = snapshot.conversation.config
            val assistant = activeAssistant
            val baseTools = buildList {
                if ("time_info" in enabledLocalToolNames) add(LocalTimeInfoFunctionTool.create())
                if (config?.webSearchEnabled == true) addAll(activeSearchTools)
                if (config?.agentModeEnabled == true) {
                    // The request path reports this failure through the chat session. Keep the
                    // background registry refresh alive so a damaged catalog cannot crash UI.
                    val selectedSkills = try {
                        skillsRepository.enabledSkills(config.enabledSkills)
                    } catch (_: SkillRepositoryUnavailableException) {
                        emptyList()
                    }
                    addAll(AgentSkillTools.create(selectedSkills))
                    if (activeWorkspaceId != null) addAll(WorkspaceFileTools.create(workspaceFileStore))
                }
                val memoryEnabled = assistant?.get("enableMemory")
                    ?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
                if (memoryEnabled) {
                    val global = assistant?.get("useGlobalMemory")
                        ?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
                    val memoryId = if (global) MemoryRepository.GLOBAL_MEMORY_ID else {
                        assistant?.get("memoryId")?.let { (it as? JsonPrimitive)?.contentOrNull }
                            ?.takeIf(String::isNotBlank) ?: snapshot.conversation.assistantId
                    }
                    addAll(buildMemoryFunctionTools(memoryRepository, memoryId))
                }
            }
            val registry = runCatching {
                mcpToolDiscoveryWarning = null
                mcpRegistryFactory.createRegistry(mcpCatalog, config?.mcpServerIds.orEmpty(), baseTools)
            }.getOrElse { FunctionToolRegistry(baseTools) }
            if (session.updateToolRegistry(registry.takeIf { it.definitions.isNotEmpty() })) {
                activeToolDefinitions = registry.definitions
            }
        }
    }
    val selectProfile: (String?) -> Boolean = { id ->
        if (!snapshot.isGenerating && !profileLoad.isFailure) {
            val next = catalog.copy(activeProfileId = id)
            if (profileRepository.save(next)) {
                catalog = next
                activeProfileId = id
                val currentConfig = session.snapshot.value.conversation.config ?: initialConversation.config ?: ConversationConfig()
                val reasoningLevel = currentConfig.effectiveReasoningLevel
                session.updateConfig(
                    currentConfig.withProviderProfile(next.profiles.firstOrNull { it.id == id })
                        .copy(reasoningLevel = reasoningLevel, reasoningEnabled = null),
                )
                true
            } else false
        } else false
    }
    val saveCatalog: (ProviderProfileCatalog) -> Unit = { next ->
        catalog = next
        activeProfileId = next.activeProfileId
        val currentConfig = session.snapshot.value.conversation.config ?: initialConversation.config ?: ConversationConfig()
        val reasoningLevel = currentConfig.effectiveReasoningLevel
        session.updateConfig(
            currentConfig.withProviderProfile(next.profiles.firstOrNull { it.id == next.activeProfileId })
                .copy(reasoningLevel = reasoningLevel, reasoningEnabled = null),
        )
    }
    val updateReasoningLevel: (ReasoningLevel) -> Unit = { level ->
        val state = session.snapshot.value
        if (!saving && !state.isGenerating && !conversationLoadFailed) {
            val currentConfig = state.conversation.config
                ?: profile?.toConversationConfig()
                ?: ConversationConfig(providerId = activeProfileId)
            session.updateConfig(currentConfig.withReasoningLevel(level))
        }
    }
    val recoverLegacyPrimary: () -> Unit = {
        val recovered = runCatching(conversationRepository::recoverAfterCorruptLibrary).getOrNull()
        if (recovered == null) {
            conversationRecoveryFailed = true
        } else {
            library = recovered
            conversationLoadFailed = false
            conversationRecoveryFailed = false
            conversationSessionRevision += 1
        }
    }

    val writer = remember(conversationRepository) { Mutex() }
    val latestLibrary = rememberUpdatedState(library)
    var persistenceFailed by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var favoritesOpen by remember { mutableStateOf(false) }
    var pendingChatScrollTarget by remember { mutableStateOf<ChatMessageScrollTarget?>(null) }
    var capsuleImportOpen by remember { mutableStateOf(false) }
    var capsuleExportOpen by remember { mutableStateOf(false) }
    var assistantSettingsOpen by remember { mutableStateOf(false) }
    var installedAssistantSkills by remember(skillsRepository) { mutableStateOf<List<AssistantSkillOption>>(emptyList()) }
    var mcpServersOpen by remember { mutableStateOf(false) }
    var memoryOpen by remember { mutableStateOf(false) }
    var workspaceOpen by remember { mutableStateOf(false) }
    var renameConversation by remember { mutableStateOf<ChatConversation?>(null) }
    var renameConversationTitle by remember { mutableStateOf("") }
    var deleteConversation by remember { mutableStateOf<ChatConversation?>(null) }
    var selectedFolderId by remember(library.active.assistantId) { mutableStateOf<String?>(null) }
    LaunchedEffect(assistantSettingsOpen, skillsRepository) {
        if (assistantSettingsOpen) {
            installedAssistantSkills = when (val result = skillsRepository.load()) {
                is SkillRepositoryResult.Success -> result.skills.map { AssistantSkillOption(it.metadata.name, it.metadata.description) }
                is SkillRepositoryResult.Failure -> emptyList()
            }
        }
    }
    LaunchedEffect(activeWorkspaceId) {
        workspaceOpen = false
    }
    val base = library
    suspend fun persist(next: ConversationLibrary): Boolean = withContext(Dispatchers.Default) {
        runCatching { conversationRepository.save(next) }.getOrDefault(false)
    }
    val commitLibrary: (ConversationLibrary) -> Unit = { next ->
        if (!saving && !session.snapshot.value.isGenerating && library === base) {
            saving = true
            scope.launch {
                try {
                    writer.withLock {
                        val committed = next.mergeOutgoingSessionBeforeSwitch(
                            previousActiveId = base.activeId,
                            sessionSnapshot = session.snapshot.value.conversation,
                        )
                        persistenceFailed = !persist(committed)
                        if (!persistenceFailed) {
                            library = committed
                            if (committed.activeId != base.activeId) historyOpen = false
                        }
                    }
                } finally {
                    saving = false
                }
            }
        }
    }
    val createNewConversation: () -> Unit = {
        if (!saving && !session.snapshot.value.isGenerating && !conversationLoadFailed) {
            val active = library.active
            val activeAssistant = runCatching(assistantRepository::load).getOrNull()
            val assistantId = activeAssistant?.currentAssistantId ?: active.assistantId
            val assistant = assistantId?.let { activeAssistant?.entries?.get(it) }
            val baseConfig = active.config ?: profile?.toConversationConfig()
            val config = assistant?.initialConversationConfigForProviders(
                catalog = catalog,
                fallback = baseConfig,
                fallbackProfileId = active.config?.providerId ?: profile?.id,
                builtInSearchEnabled = baseConfig?.builtInSearchEnabled == true,
            ) ?: active.config
            val fresh = ChatConversation(
                id = Uuid.random().toString(),
                assistantId = assistantId,
                createdAtEpochMillis = Clock.System.now().toEpochMilliseconds(),
                config = config,
                folderId = active.folderId.takeIf { active.assistantId == assistantId },
                systemPrompt = assistant?.assistant?.get("systemPrompt")
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull },
            )
            commitLibrary(library.create(fresh))
        }
    }
    val createConversationFolder: (String) -> Unit = { name ->
        val assistantId = library.active.assistantId
        if (!saving && !session.snapshot.value.isGenerating && name.isNotBlank()) {
            commitLibrary(library.createFolder(
                ConversationFolder(
                    id = Uuid.random().toString(),
                    assistantId = assistantId,
                    name = name.trim(),
                    sortIndex = library.folders.count { it.assistantId == assistantId },
                    createdAt = Clock.System.now().toEpochMilliseconds(),
                ),
            ))
        }
    }
    val renameConversationFolder: (String, String) -> Unit = { id, name ->
        if (!saving && !session.snapshot.value.isGenerating && name.isNotBlank()) {
            commitLibrary(library.renameFolder(id, name.trim()))
        }
    }
    val deleteConversationFolder: (String) -> Unit = { id ->
        if (!saving && !session.snapshot.value.isGenerating) commitLibrary(library.deleteFolder(id))
    }
    val forkMessage: (ChatMessage) -> Unit = { message ->
        if (!saving && !session.snapshot.value.isGenerating) {
            val source = session.snapshot.value.conversation
            val forked = library.update(source).forkAtMessage(
                sourceConversationId = source.id,
                messageId = message.id,
                newConversationId = Uuid.random().toString(),
                nowEpochMillis = Clock.System.now().toEpochMilliseconds(),
                newNodeId = { Uuid.random().toString() },
                newMessageId = { _, _ -> Uuid.random().toString() },
            )
            commitLibrary(forked)
        }
    }
    val setNodeFavorite: (String, Boolean) -> Unit = { nodeId, favorite ->
        if (!saving && !session.snapshot.value.isGenerating) {
            val current = session.snapshot.value.conversation
            val node = current.nodes.firstOrNull { it.id == nodeId }
            if (node != null && node.isFavorite != favorite) {
                session.setNodeFavorite(nodeId, favorite)?.let { updated ->
                    commitLibrary(library.update(updated))
                }
            }
        }
    }
    val openFavoriteMessage: (String, String) -> Unit = { conversationId, nodeId ->
        val conversation = library.conversations.firstOrNull { it.id == conversationId }
        val node = conversation?.nodes?.firstOrNull { it.id == nodeId }
        val message = node?.selected
        if (conversation != null && message != null) {
            if (conversation.id != library.activeId) {
                commitLibrary(library.select(conversation.id))
            }
            if (conversation.id == session.snapshot.value.conversation.id) {
                val alternativeIndex = node.alternatives.indexOfFirst { it.id == message.id }
                if (alternativeIndex >= 0) session.selectBranch(node.id, alternativeIndex)
            }
            val requestId = (pendingChatScrollTarget?.requestId ?: 0L) + 1L
            pendingChatScrollTarget = ChatMessageScrollTarget(conversation.id, node.id, message.id, requestId)
            favoritesOpen = false
        }
    }
    val removeFavoriteMessage: (String, String) -> Unit = { conversationId, nodeId ->
        if (conversationId == session.snapshot.value.conversation.id) {
            setNodeFavorite(nodeId, false)
        } else {
            val conversation = library.conversations.firstOrNull { it.id == conversationId }
            if (conversation != null && conversation.nodes.any { it.id == nodeId && it.isFavorite }) {
                val updated = conversation.copy(
                    nodes = conversation.nodes.map { node ->
                        if (node.id == nodeId) node.setFavorite(false) else node
                    },
                )
                commitLibrary(library.update(updated))
            }
        }
    }
    val restoreFavoriteMessage: (String, String) -> Unit = { conversationId, nodeId ->
        if (conversationId == session.snapshot.value.conversation.id) {
            setNodeFavorite(nodeId, true)
        } else {
            val conversation = library.conversations.firstOrNull { it.id == conversationId }
            if (conversation != null && conversation.nodes.any { it.id == nodeId && !it.isFavorite }) {
                val updated = conversation.copy(
                    nodes = conversation.nodes.map { node ->
                        if (node.id == nodeId) node.setFavorite(true) else node
                    },
                )
                commitLibrary(library.update(updated))
            }
        }
    }
    val importCapsuleBatch: suspend (List<PreparedConversationLibraryImport>) -> ConversationLibraryImportResult = { prepared ->
        saving = true
        try {
            writer.withLock {
                val current = latestLibrary.value
                val incomingFolders = androidConversationFoldersFrom(prepared.map { it.conversation })
                val folderIds = mutableMapOf<String, String>()
                val foldersToAdd = mutableListOf<ConversationFolder>()
                incomingFolders.forEach { incoming ->
                    val existing = current.folders.firstOrNull { it.id == incoming.id }
                    when {
                        existing == null -> foldersToAdd += incoming
                        existing.assistantId == incoming.assistantId && existing.name == incoming.name -> Unit
                        else -> {
                            val remapped = incoming.copy(id = Uuid.random().toString())
                            folderIds[incoming.id] = remapped.id
                            foldersToAdd += remapped
                        }
                    }
                }
                val normalizedPrepared = prepared.map { item ->
                    val oldFolderId = item.conversation.folderId
                    val newFolderId = oldFolderId?.let { folderIds[it] } ?: oldFolderId
                    if (newFolderId == oldFolderId) item else item.copy(
                        conversation = item.conversation.copy(
                            folderId = newFolderId,
                            folderAssignmentModified = true,
                        ),
                    )
                }
                val currentWithImportedFolders = current.copy(folders = current.folders + foldersToAdd)
                val result = ConversationLibraryImportCoordinator.importBatch(
                    current = currentWithImportedFolders,
                    prepared = normalizedPrepared,
                    persist = { next ->
                        val committed = next.mergeOutgoingSessionBeforeSwitch(
                            previousActiveId = current.activeId,
                            sessionSnapshot = session.snapshot.value.conversation,
                        )
                        val saved = persist(committed)
                        persistenceFailed = !saved
                        if (saved) library = committed
                        saved
                    },
                )
                if (result !is ConversationLibraryImportResult.Committed) {
                    persistenceFailed = result is ConversationLibraryImportResult.PersistenceFailed
                }
                result
            }
        } finally {
            saving = false
        }
    }
    val applyAndroidBackupSettings: suspend (AndroidBackupSettingsImportPlan?, List<StoredMemoryFile>) -> AndroidBackupSettingsApplyResult = { plan, memoryFiles ->
        val result = withContext(Dispatchers.Default) {
            AndroidBackupMemoryImportCoordinator.apply(memoryFiles, memoryFileStore) {
                if (plan == null) AndroidBackupSettingsApplyResult.Applied(0, 0, 0)
                else AndroidBackupSettingsImportAdapter.apply(
                    plan = plan,
                    assistantStore = assistantStore,
                    providerStore = providerProfileStore,
                    providerRepository = profileRepository,
                    vault = credentialVault,
                    mcpServerRepository = mcpCatalogRepository,
                )
            }
        }
        var mcpRefreshWarning: String? = null
        if (result is AndroidBackupSettingsApplyResult.Applied && plan != null) {
            assistantCatalog = runCatching(assistantRepository::load).getOrElse { AssistantProfileCatalog.empty() }
            val updatedProviderCatalog = runCatching(profileRepository::load).getOrElse { catalog }
            catalog = updatedProviderCatalog
            if (activeProfileId == null) activeProfileId = updatedProviderCatalog.activeProfileId
            val updatedMcpCatalog = runCatching(mcpCatalogRepository::load).getOrNull()
            if (updatedMcpCatalog == null) {
                mcpCatalogFailed = true
                mcpRefreshWarning = "MCP 数据已保存，但界面未能刷新服务器列表；重新打开 MCP 设置后可重试加载。"
            } else {
                mcpCatalog = updatedMcpCatalog
                mcpCatalogFailed = false
            }
        }
        if (result is AndroidBackupSettingsApplyResult.Applied && mcpRefreshWarning != null) {
            result.copy(warnings = result.warnings + mcpRefreshWarning)
        } else result
    }
    LaunchedEffect(session, conversationRepository) {
        if (!conversationLoadFailed) {
            // StateFlow conflates deltas during a write. Never cancel a running file replacement.
            session.snapshot.map { it.conversation }.distinctUntilChanged().collect { conversation ->
                writer.withLock {
                    val current = latestLibrary.value
                    if (current.activeId == conversation.id) {
                        val draft = current.active.draftText
                        val next = current.update(conversation.copy(draftText = draft))
                        if (persist(next)) {
                            // The composer may have changed its draft while the storage write was
                            // suspended. Merge that latest text before publishing the session snapshot.
                            val merged = next.mergeLatestDraftFrom(library, conversation.id)
                            library = merged
                            persistenceFailed = merged != next && !persist(merged)
                        } else {
                            persistenceFailed = true
                        }
                    }
                }
                if (session.snapshot.value.isGenerating) delay(750)
            }
        }
    }

    val updateDraft: (String, String) -> Unit = { id, text ->
        val current = library
        val conversation = current.conversations.firstOrNull { it.id == id }
        if (conversation != null) {
            val next = current.update(conversation.copy(draftText = text))
            library = next
            scope.launch {
                // Persist the newest library snapshot after acquiring the writer. Capturing `next`
                // here lets a queued draft write overwrite messages or metadata saved meanwhile.
                writer.withLock { persistenceFailed = !persist(library) }
            }
        }
    }

    RikkaHubAppleTheme(darkTheme = darkThemeOverride ?: isSystemInDarkTheme()) {
        if (assistantSettingsOpen) {
            Dialog(onDismissRequest = { assistantSettingsOpen = false }) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 860.dp),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("助手设置", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { assistantSettingsOpen = false }) { Text("完成") }
                        }
                        AssistantProfilesPanel(
                            repository = assistantRepository,
                            credentialVault = credentialVault,
                            availableMcpServers = mcpCatalog.assistantOptions().map { AssistantMcpServerOption(it.id, it.name) },
                            availableSkills = installedAssistantSkills,
                            modifier = Modifier.weight(1f),
                            onCatalogPersisted = { next ->
                                assistantCatalog = next
                                val selectedId = next.currentAssistantId ?: return@AssistantProfilesPanel
                                val current = library.active
                                if (current.selectedMessages.isEmpty() && current.assistantId != selectedId) {
                                    val assistant = next.entries[selectedId] ?: return@AssistantProfilesPanel
                                    val baseConfig = current.config ?: profile?.toConversationConfig()
                                    val mapped = assistant.initialConversationConfigForProviders(
                                        catalog = catalog,
                                        fallback = baseConfig,
                                        fallbackProfileId = current.config?.providerId ?: profile?.id,
                                        builtInSearchEnabled = baseConfig?.builtInSearchEnabled == true,
                                    )
                                    val updated = current.copy(
                                        assistantId = selectedId,
                                        config = mapped,
                                        systemPrompt = assistant.assistant["systemPrompt"]
                                            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull },
                                    )
                                    session.updateConfig(mapped)
                                    commitLibrary(library.update(updated))
                                }
                            },
                        )
                        val selectedAssistantId = assistantCatalog.currentAssistantId
                        val selectedAssistant = selectedAssistantId?.let { assistantCatalog.entries[it] }
                        PromptInjectionProfilesPanel(
                            repository = promptInjectionRepository,
                            selectedModeInjectionIds = selectedAssistant?.assistant?.let { assistantStringSet(it, "modeInjectionIds") }.orEmpty(),
                            selectedLorebookIds = selectedAssistant?.assistant?.let { assistantStringSet(it, "lorebookIds") }.orEmpty(),
                            modifier = Modifier.heightIn(max = 300.dp),
                            onSelectionChanged = { modeIds, lorebookIds ->
                                val assistantId = selectedAssistantId ?: return@PromptInjectionProfilesPanel
                                val saved = assistantRepository.update(
                                    assistantId,
                                    AssistantPatch(
                                        modeInjectionIds = PatchField.Set(modeIds),
                                        lorebookIds = PatchField.Set(lorebookIds),
                                    ),
                                )
                                if (saved) {
                                    val nextCatalog = runCatching(assistantRepository::load).getOrElse { assistantCatalog }
                                    assistantCatalog = nextCatalog
                                    val current = library.active
                                    if (current.assistantId == assistantId && current.selectedMessages.isEmpty()) {
                                        val assistant = nextCatalog.entries[assistantId]?.assistant
                                        if (assistant != null) {
                                            val mapped = nextCatalog.entries.getValue(assistantId).initialConversationConfigForProviders(
                                                catalog = catalog,
                                                fallback = current.config ?: profile?.toConversationConfig(),
                                                fallbackProfileId = current.config?.providerId ?: profile?.id,
                                                builtInSearchEnabled = current.config?.builtInSearchEnabled == true,
                                            )
                                            val updated = current.copy(config = mapped)
                                            session.updateConfig(mapped)
                                            commitLibrary(library.update(updated))
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        if (mcpServersOpen) {
            Dialog(onDismissRequest = { mcpServersOpen = false }) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 860.dp),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("MCP 服务器", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { mcpServersOpen = false }) { Text("完成") }
                        }
                        if (mcpCatalogFailed) {
                            Text("MCP 配置读取失败；修复本地存储后可重试。", color = MaterialTheme.colorScheme.error)
                        }
                        McpServerProfilesPanel(
                            catalog = mcpCatalog,
                            credentialVault = credentialVault,
                            saving = saving,
                            onSave = { server ->
                                val saved = runCatching { mcpCatalogRepository.update(server) }.getOrDefault(false)
                                if (saved) {
                                    mcpCatalog = runCatching(mcpCatalogRepository::load).getOrElse { mcpCatalog }
                                    mcpCatalogFailed = false
                                }
                                saved
                            },
                            onRemove = { id ->
                                val saved = runCatching { mcpCatalogRepository.remove(id) }.getOrDefault(false)
                                if (saved) {
                                    mcpCatalog = runCatching(mcpCatalogRepository::load).getOrElse { mcpCatalog }
                                    mcpCatalogFailed = false
                                }
                                saved
                            },
                            onDisconnect = mcpBoundary::disconnect,
                            onTestConnection = { server ->
                                try {
                                    McpProfileConnectionTestResult.Connected(mcpBoundary.listTools(server.id).size)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: McpProtocolException) {
                                    val message = failure.message.orEmpty()
                                    if (message.endsWith("HTTP 401") || message.endsWith("HTTP 403")) {
                                        McpProfileConnectionTestResult.AuthenticationRequired
                                    } else {
                                        McpProfileConnectionTestResult.Failed
                                    }
                                } catch (_: Exception) {
                                    McpProfileConnectionTestResult.Failed
                                }
                            },
                            onListPrompts = { server -> mcpBoundary.listPrompts(server.id) },
                            onGetPrompt = { server, promptName, arguments ->
                                mcpBoundary.getPrompt(server.id, promptName, arguments)
                            },
                            onPromptSelected = { prompt ->
                                updateDraft(library.activeId, prompt.text)
                                pendingMcpPromptImages = pendingMcpPromptImages + prompt.imageParts
                            },
                            onListResources = { server -> mcpBoundary.listResources(server.id) },
                            onListResourceTemplates = { server -> mcpBoundary.listResourceTemplates(server.id) },
                            onReadResource = { server, uri -> mcpBoundary.readResource(server.id, uri) },
                            onResourceSelected = { draft -> updateDraft(library.activeId, draft) },
                            onResourceImageSelected = { image -> pendingMcpPromptImages = pendingMcpPromptImages + image },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        if (skillsOpen) {
            Dialog(onDismissRequest = { skillsOpen = false }) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 860.dp),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Skills", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { skillsOpen = false }) { Text("完成") }
                        }
                        SkillsProfilesPanel(
                            repository = skillsRepository,
                            modifier = Modifier.weight(1f),
                            onCatalogChanged = { skillsCatalogRevision++ },
                        )
                    }
                }
            }
        }
        if (memoryOpen) {
            Dialog(onDismissRequest = { memoryOpen = false }) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 860.dp),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("助手记忆", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { memoryOpen = false }) { Text("完成") }
                        }
                        Text(
                            if (assistantMemoryEnabled) "记忆已启用：个人资料会加入聊天上下文，其他文件由助手按需读取。"
                            else "当前助手未启用记忆。文件保存在本机，启用后可用于聊天。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        MemoryFilesPanel(
                            repository = memoryRepository,
                            memoryId = activeMemoryId,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        if (workspaceOpen && activeWorkspaceId != null) {
            WorkspaceFileBrowserDialog(
                store = workspaceFileStore,
                onDismiss = { workspaceOpen = false },
            )
        }
        if (capsuleExportOpen) {
            ConversationCapsuleExportDialog(
                conversation = library.active,
                enabled = !saving && !snapshot.isGenerating,
                readAttachment = capsuleAttachmentReader::read,
                onSaveArchive = { _, suggestedFileName, archiveBytes ->
                    capsuleArchiveSaver.save(suggestedFileName, archiveBytes)
                    capsuleExportOpen = false
                },
                onDismiss = { capsuleExportOpen = false },
            )
        }
        if (capsuleImportOpen) {
            ConversationCapsuleImportDialog(
                library = library,
                enabled = !saving && !snapshot.isGenerating && !conversationLoadFailed,
                assistantStore = assistantStore,
                providerRepository = profileRepository,
                mcpServerRepository = mcpCatalogRepository,
                onDismiss = { capsuleImportOpen = false },
                onImport = importCapsuleBatch,
                onApplyAndroidSettings = applyAndroidBackupSettings,
            )
        }
        renameConversation?.let { conversation ->
            AlertDialog(
                onDismissRequest = { renameConversation = null },
                title = { Text("重命名会话") },
                text = {
                    OutlinedTextField(
                        value = renameConversationTitle,
                        onValueChange = { renameConversationTitle = it },
                        label = { Text("会话名称") },
                        singleLine = true,
                        enabled = !saving && !snapshot.isGenerating,
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !saving && !snapshot.isGenerating && renameConversationTitle.isNotBlank(),
                        onClick = {
                            val title = renameConversationTitle.trim()
                            if (title.isNotEmpty()) commitLibrary(library.rename(conversation.id, title))
                            renameConversation = null
                        },
                    ) { Text("保存") }
                },
                dismissButton = {
                    TextButton(onClick = { renameConversation = null }) { Text("取消") }
                },
            )
        }
        deleteConversation?.let { conversation ->
            AlertDialog(
                onDismissRequest = { deleteConversation = null },
                title = { Text("删除会话？") },
                text = { Text("“${conversation.title.ifBlank { "新对话" }}”及其消息将从此设备移除。") },
                confirmButton = {
                    TextButton(
                        enabled = !saving && !snapshot.isGenerating && library.conversations.size > 1,
                        onClick = {
                            if (library.conversations.size > 1) commitLibrary(library.delete(conversation.id))
                            deleteConversation = null
                        },
                    ) { Text("删除") }
                },
                dismissButton = {
                    TextButton(onClick = { deleteConversation = null }) { Text("取消") }
                },
            )
        }
        if (historyOpen) {
            val current = remember(base, snapshot.conversation, library.active.draftText) {
                base.update(snapshot.conversation.copy(draftText = library.active.draftText))
            }
            ConversationHistory(
                current,
                saving,
                persistenceFailed,
                dismiss = { historyOpen = false },
                commit = commitLibrary,
                onMessageSelected = { target ->
                    val activeConversation = session.snapshot.value.conversation
                    if (activeConversation.id == target.conversationId) {
                        val alternativeIndex = activeConversation.nodes
                            .firstOrNull { it.id == target.nodeId }
                            ?.alternatives
                            ?.indexOfFirst { it.id == target.messageId }
                            ?: -1
                        if (alternativeIndex >= 0) session.selectBranch(target.nodeId, alternativeIndex)
                    }
                    pendingChatScrollTarget = target
                },
            )
        }
        if (favoritesOpen) {
            Dialog(onDismissRequest = { favoritesOpen = false }) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 860.dp),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("收藏消息", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { favoritesOpen = false }) { Text("完成") }
                        }
                        FavoriteMessagesPanel(
                            conversations = library.conversations,
                            onOpenMessage = openFavoriteMessage,
                            onRemoveFavorite = removeFavoriteMessage,
                            onRestoreFavorite = restoreFavoriteMessage,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
        }
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(insets).padding(16.dp)) {
                val containerWidth = maxWidth
                val wide = containerWidth >= 840.dp
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxSize()) {
                        if (containerWidth >= 1100.dp) {
                            Column(Modifier.width(250.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("会话", style = MaterialTheme.typography.titleLarge)
                                Button(
                                    enabled = !saving && !snapshot.isGenerating && !conversationLoadFailed,
                                    onClick = createNewConversation,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("新建会话") }
                                ConversationFolderControls(
                                    folders = library.folders,
                                    assistantId = library.active.assistantId,
                                    selectedFolderId = selectedFolderId,
                                    enabled = !saving && !snapshot.isGenerating && !conversationLoadFailed,
                                    onSelect = { selectedFolderId = it },
                                    onCreate = createConversationFolder,
                                    onRename = renameConversationFolder,
                                    onDelete = { id ->
                                        deleteConversationFolder(id)
                                        if (selectedFolderId == id) selectedFolderId = null
                                    },
                                )
                                ConversationHistoryList(
                                    conversations = library.conversations.filter { selectedFolderId == null || it.folderId == selectedFolderId },
                                    selectedId = library.activeId,
                                    enabled = !saving && !snapshot.isGenerating && !conversationLoadFailed,
                                    enableMessageSearch = true,
                                    folders = library.folders,
                                    onMoveToFolder = { chat, folderId -> commitLibrary(library.moveToFolder(chat.id, folderId)) },
                                    onMessageSelect = { chat, target ->
                                        if (chat.id == library.activeId) {
                                            val node = session.snapshot.value.conversation.nodes
                                                .firstOrNull { it.id == target.nodeId }
                                            val alternativeIndex = node?.alternatives?.indexOfFirst { it.id == target.messageId } ?: -1
                                            if (alternativeIndex >= 0) session.selectBranch(target.nodeId, alternativeIndex)
                                        } else {
                                            commitLibrary(library.update(chat).select(chat.id))
                                        }
                                        pendingChatScrollTarget = target
                                    },
                                    onSelect = { chat -> if (chat.id != library.activeId) commitLibrary(library.select(chat.id)) },
                                    onPinnedChange = { chat, pinned -> commitLibrary(library.setPinned(chat.id, pinned)) },
                                    onRename = { chat -> renameConversation = chat; renameConversationTitle = chat.title },
                                    onDelete = { chat -> if (library.conversations.size > 1) deleteConversation = chat },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Column(
                            Modifier.width(if (containerWidth >= 1100.dp) 300.dp else 340.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Header(
                                darkTheme = darkThemeOverride ?: isSystemInDarkTheme(),
                                onToggle = { darkThemeOverride = it },
                                latexEnabled = latexRendering.enabled,
                                onLatexToggle = latexRendering.onEnabledChange,
                            )
                            ProviderPanel(catalog, activeProfileId, profileRepository, credentialVault, client, oauthRegistry, oauthCoordinator, searchPreferenceStore, jinaSearchUrl, jinaScrapeUrl, profileLoad.isFailure, !snapshot.isGenerating && !profileLoad.isFailure, onSelect = selectProfile, onSaved = saveCatalog, onSearchCredentialChanged = { exaCredentialRevision++ }, onSearchProviderSelected = { preferredSearchProviderId = it })
                        }
                        ChatPanel(Modifier.weight(1f).fillMaxHeight(), profile, snapshot, session, library.active.draftText, conversationLoadFailed, persistenceFailed, saving, latexRendering.enabled, library.active.androidRawPayload != null, updateDraft, updateReasoningLevel, onNewConversation = createNewConversation, onHistory = { historyOpen = true }, onFavorites = { favoritesOpen = true }, onImportCapsule = { capsuleImportOpen = true }, onExportCapsule = { capsuleExportOpen = true }, onAssistants = { assistantSettingsOpen = true }, onMcpServers = { mcpServersOpen = true }, onSkills = { skillsOpen = true }, onWorkspace = { workspaceOpen = true }, workspaceEnabled = activeWorkspaceId != null, onMemory = { memoryOpen = true }, onForkMessage = forkMessage, onSetNodeFavorite = setNodeFavorite, pendingScrollTarget = pendingChatScrollTarget, onScrollTargetConsumed = { target -> if (pendingChatScrollTarget?.requestId == target.requestId) pendingChatScrollTarget = null }, onRecoverLegacyPrimary = recoverLegacyPrimary, conversationRecoveryFailed = conversationRecoveryFailed, mcpToolDiscoveryWarning = mcpToolDiscoveryWarning, pendingMcpPromptImages = pendingMcpPromptImages, onPendingMcpPromptImagesChange = { pendingMcpPromptImages = it })
                    }
                } else {
                    var providerPanelOpen by remember { mutableStateOf(profile == null) }
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Header(darkThemeOverride ?: isSystemInDarkTheme(), { darkThemeOverride = it }, latexRendering.enabled, latexRendering.onEnabledChange, Modifier.weight(1f))
                            TextButton(onClick = { providerPanelOpen = !providerPanelOpen }) {
                                Text(if (providerPanelOpen) "收起提供方" else "提供方")
                            }
                        }
                        if (providerPanelOpen) {
                            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                                ProviderPanel(catalog, activeProfileId, profileRepository, credentialVault, client, oauthRegistry, oauthCoordinator, searchPreferenceStore, jinaSearchUrl, jinaScrapeUrl, profileLoad.isFailure, !snapshot.isGenerating && !profileLoad.isFailure, onSelect = selectProfile, onSaved = saveCatalog, onSearchCredentialChanged = { exaCredentialRevision++ }, onSearchProviderSelected = { preferredSearchProviderId = it })
                            }
                        }
                        ChatPanel(Modifier.weight(1f).fillMaxWidth(), profile, snapshot, session, library.active.draftText, conversationLoadFailed, persistenceFailed, saving, latexRendering.enabled, library.active.androidRawPayload != null, updateDraft, updateReasoningLevel, onNewConversation = createNewConversation, onHistory = { historyOpen = true }, onFavorites = { favoritesOpen = true }, onImportCapsule = { capsuleImportOpen = true }, onExportCapsule = { capsuleExportOpen = true }, onAssistants = { assistantSettingsOpen = true }, onMcpServers = { mcpServersOpen = true }, onSkills = { skillsOpen = true }, onWorkspace = { workspaceOpen = true }, workspaceEnabled = activeWorkspaceId != null, onMemory = { memoryOpen = true }, onForkMessage = forkMessage, onSetNodeFavorite = setNodeFavorite, pendingScrollTarget = pendingChatScrollTarget, onScrollTargetConsumed = { target -> if (pendingChatScrollTarget?.requestId == target.requestId) pendingChatScrollTarget = null }, onRecoverLegacyPrimary = recoverLegacyPrimary, conversationRecoveryFailed = conversationRecoveryFailed, mcpToolDiscoveryWarning = mcpToolDiscoveryWarning, pendingMcpPromptImages = pendingMcpPromptImages, onPendingMcpPromptImagesChange = { pendingMcpPromptImages = it })
                    }
                }
            }
        }
    }
}

private fun isSafeWorkspaceId(value: String): Boolean =
    value.isNotBlank() && value.length <= 128 && value != "." && value != ".." &&
        '/' !in value && WorkspaceFileTools.isSafeRelativePath(value)

private fun ProviderProtocol.displayLabel() = when (this) {
    ProviderProtocol.OPENAI -> "OpenAI Compatible"
    ProviderProtocol.OPENAI_RESPONSES -> "OpenAI Responses"
    ProviderProtocol.ANTHROPIC -> "Anthropic"
    ProviderProtocol.GEMINI -> "Gemini"
}

private fun ProviderProtocol.defaultEndpoint() = when (this) {
    ProviderProtocol.OPENAI -> "https://api.openai.com/v1"
    ProviderProtocol.OPENAI_RESPONSES -> "https://api.openai.com/v1"
    ProviderProtocol.ANTHROPIC -> "https://api.anthropic.com"
    ProviderProtocol.GEMINI -> "https://generativelanguage.googleapis.com"
}

private fun OpenAiCompatibleProfile.toConversationConfig(reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO) =
    ConversationConfig(providerId = id, modelId = modelId, modelNameSnapshot = modelId, reasoningLevel = reasoningLevel)

@Composable
private fun Header(darkTheme: Boolean, onToggle: (Boolean) -> Unit, latexEnabled: Boolean, onLatexToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("RikkaHub", style = MaterialTheme.typography.headlineMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("3.4.1 · Apple", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { onToggle(!darkTheme) }) { Text(if (darkTheme) "深色" else "浅色") }
        }
        LatexRenderingToggle(enabled = latexEnabled, onEnabledChange = onLatexToggle)
    }
}

@Composable
private fun ProviderPanel(
    catalog: ProviderProfileCatalog,
    activeId: String?,
    repository: ProviderProfileRepository,
    vault: CredentialVault,
    client: HttpClient,
    oauthRegistry: OAuthPendingSessionRegistry,
    oauthCoordinator: OAuthFlowCoordinator,
    searchPreferenceStore: StringPreferenceStore,
    configuredJinaSearchUrl: String,
    configuredJinaScrapeUrl: String,
    loadFailed: Boolean,
    interactionEnabled: Boolean,
    onSelect: (String?) -> Boolean,
    onSaved: (ProviderProfileCatalog) -> Unit,
    onSearchCredentialChanged: () -> Unit,
    onSearchProviderSelected: (String?) -> Unit,
) {
    val selected = catalog.profiles.firstOrNull { it.id == activeId }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val oauthResult by oauthRegistry.lastResult.collectAsState()
    var protocol by remember(selected?.id) { mutableStateOf(selected?.protocol ?: ProviderProtocol.OPENAI) }
    var name by remember(selected?.id) { mutableStateOf(selected?.name.orEmpty()) }
    var baseUrl by remember(selected?.id) { mutableStateOf(selected?.baseUrl ?: protocol.defaultEndpoint()) }
    var modelId by remember(selected?.id) { mutableStateOf(selected?.modelId.orEmpty()) }
    var customBodyJson by remember(selected?.id) { mutableStateOf(selected?.customBody?.toString() ?: "{}") }
    var customHeaders by remember(selected?.id) {
        mutableStateOf(
            selected?.let { profile ->
                profile.customHeaderNames.map { headerName ->
                    ProviderHeaderDraft(
                        name = headerName,
                        originalName = headerName,
                        hasStoredValue = vault.getSecret(profile.id, "header:$headerName") != null,
                    )
                }
            }.orEmpty() + ProviderHeaderDraft(),
        )
    }
    var apiKey by remember(selected?.id) { mutableStateOf("") }
    val modelDiscovery = remember(client, vault, selected?.id, apiKey) {
        OpenAiCompatibleModelDiscovery(
            client,
            selected?.let { ProviderCredentialDraftVault(vault, it.id, apiKey) } ?: vault,
        )
    }
    var configuredKey by remember(selected?.id) { mutableStateOf(selected?.let { vault.getSecret(it.id, "apiKey") != null } == true) }
    var exaApiKey by remember(vault) { mutableStateOf("") }
    var braveApiKey by remember(vault) { mutableStateOf("") }
    var tavilyApiKey by remember(vault) { mutableStateOf("") }
    var kimiApiKey by remember(vault) { mutableStateOf("") }
    var serperApiKey by remember(vault) { mutableStateOf("") }
    var rikkaHubApiKey by remember(vault) { mutableStateOf("") }
    var grokApiKey by remember(vault) { mutableStateOf("") }
    var grokModelDraft by remember(searchPreferenceStore) { mutableStateOf(searchPreferenceStore.getString(GROK_MODEL_KEY, DEFAULT_GROK_MODEL)) }
    var grokEndpointDraft by remember(searchPreferenceStore) { mutableStateOf(searchPreferenceStore.getString(GROK_ENDPOINT_KEY, DEFAULT_GROK_ENDPOINT)) }
    var grokSystemPromptDraft by remember(searchPreferenceStore) { mutableStateOf(searchPreferenceStore.getString(GROK_SYSTEM_PROMPT_KEY, DEFAULT_GROK_SYSTEM_PROMPT)) }
    var zhipuApiKey by remember(vault) { mutableStateOf("") }
    var deepSeekApiKey by remember(vault) { mutableStateOf("") }
    var jinaApiKey by remember(vault) { mutableStateOf("") }
    var doubaoApiKey by remember(vault) { mutableStateOf("") }
    var bochaApiKey by remember(vault) { mutableStateOf("") }
    var firecrawlApiKey by remember(vault) { mutableStateOf("") }
    var linkUpApiKey by remember(vault) { mutableStateOf("") }
    var perplexityApiKey by remember(vault) { mutableStateOf("") }
    var doubaoModeDraft by remember(searchPreferenceStore) {
        mutableStateOf(searchPreferenceStore.getString(DOUBAO_MODE_KEY, DEFAULT_DOUBAO_MODE).takeIf { it in setOf("global", "custom") } ?: DEFAULT_DOUBAO_MODE)
    }
    var bochaSummaryDraft by remember(searchPreferenceStore) {
        mutableStateOf(searchPreferenceStore.getString(BOCHA_SUMMARY_KEY, "true") == "true")
    }
    var linkUpDepthDraft by remember(searchPreferenceStore) {
        mutableStateOf(searchPreferenceStore.getString(LINKUP_DEPTH_KEY, DEFAULT_LINKUP_DEPTH).takeIf { it in setOf("standard", "deep") } ?: DEFAULT_LINKUP_DEPTH)
    }
    var perplexityMaxTokensDraft by remember(searchPreferenceStore) { mutableStateOf(searchPreferenceStore.getString(PERPLEXITY_MAX_TOKENS_KEY)) }
    var perplexityMaxTokensPerPageDraft by remember(searchPreferenceStore) { mutableStateOf(searchPreferenceStore.getString(PERPLEXITY_MAX_TOKENS_PER_PAGE_KEY)) }
    var jinaSearchUrlDraft by remember(searchPreferenceStore, configuredJinaSearchUrl) {
        mutableStateOf(searchPreferenceStore.getString(JINA_SEARCH_URL_KEY))
    }
    var jinaScrapeUrlDraft by remember(searchPreferenceStore, configuredJinaScrapeUrl) {
        mutableStateOf(searchPreferenceStore.getString(JINA_SCRAPE_URL_KEY))
    }
    var metasoApiKey by remember(vault) { mutableStateOf("") }
    var preferredSearchProvider by remember(vault) {
        mutableStateOf(vault.getSecret(SEARCH_PREFERENCE_CREDENTIAL_ID, SEARCH_PREFERENCE_CREDENTIAL_KEY))
    }
    var searxUrlDraft by remember(vault) { mutableStateOf(vault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_URL_CREDENTIAL).orEmpty()) }
    var searxUsernameDraft by remember(vault) { mutableStateOf(vault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_USERNAME_CREDENTIAL).orEmpty()) }
    var searxPasswordDraft by remember(vault) { mutableStateOf("") }
    var searxStatus by remember(vault) { mutableStateOf<String?>(null) }
    var exaKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(EXA_CREDENTIAL_ID, EXA_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var braveKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(BRAVE_CREDENTIAL_ID, BRAVE_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var tavilyKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(TAVILY_CREDENTIAL_ID, TAVILY_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var kimiKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(KIMI_CREDENTIAL_ID, KIMI_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var serperKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(SERPER_CREDENTIAL_ID, SERPER_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var rikkaHubKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(RIKKAHUB_SEARCH_CREDENTIAL_ID, RIKKAHUB_SEARCH_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var grokKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(GROK_SEARCH_CREDENTIAL_ID, GROK_SEARCH_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var zhipuKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(ZHIPU_CREDENTIAL_ID, ZHIPU_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var deepSeekKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(DEEPSEEK_CREDENTIAL_ID, DEEPSEEK_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var jinaKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(JINA_CREDENTIAL_ID, JINA_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var metasoKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(METASO_CREDENTIAL_ID, METASO_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var doubaoKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(DOUBAO_CREDENTIAL_ID, DOUBAO_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var bochaKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(BOCHA_CREDENTIAL_ID, BOCHA_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var firecrawlKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(FIRECRAWL_CREDENTIAL_ID, FIRECRAWL_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var linkUpKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(LINKUP_CREDENTIAL_ID, LINKUP_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var perplexityKeyConfigured by remember(vault) {
        mutableStateOf(!vault.getSecret(PERPLEXITY_CREDENTIAL_ID, PERPLEXITY_API_KEY_CREDENTIAL).isNullOrBlank())
    }
    var searxConfigured by remember(vault) {
        mutableStateOf(
            isValidSearXNGConfiguration(
                vault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_URL_CREDENTIAL),
                vault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_USERNAME_CREDENTIAL).orEmpty(),
                vault.getSecret(SEARXNG_CREDENTIAL_ID, SEARXNG_PASSWORD_CREDENTIAL).orEmpty(),
            ),
        )
    }
    var authorizationEndpoint by remember(selected?.id) { mutableStateOf(selected?.oauth?.authorizationEndpoint.orEmpty()) }
    var tokenEndpoint by remember(selected?.id) { mutableStateOf(selected?.oauth?.tokenEndpoint.orEmpty()) }
    var oauthClientId by remember(selected?.id) { mutableStateOf(selected?.oauth?.clientId.orEmpty()) }
    var oauthRedirectUri by remember(selected?.id) { mutableStateOf(selected?.oauth?.redirectUri ?: "rikkahub://oauth/callback") }
    var oauthScope by remember(selected?.id) { mutableStateOf(selected?.oauth?.scope.orEmpty()) }
    var oauthResources by remember(selected?.id) { mutableStateOf(selected?.oauth?.resources?.joinToString(", ").orEmpty()) }
    var oauthClientSecret by remember(selected?.id) { mutableStateOf("") }
    var oauthPending by remember(selected?.id) { mutableStateOf(false) }
    val oauthSessionPending = oauthPending || oauthRegistry.hasPendingSession
    var confirmDisconnectOAuth by remember(selected?.id) { mutableStateOf(false) }
    var confirmDeleteProfile by remember(selected?.id) { mutableStateOf(false) }
    var configuredOAuthSecret by remember(selected?.id) {
        mutableStateOf(selected?.let { vault.getSecret(it.id, "oauthClientSecret") != null } == true)
    }
    var status by remember { mutableStateOf<String?>(if (loadFailed) "提供方配置无法读取；请先检查本地设置文件。" else null) }
    LaunchedEffect(oauthResult) {
        if (oauthResult != null) {
            oauthPending = false
            status = when (oauthResult) {
                OAuthFlowResult.Cancelled -> "OAuth 授权已取消。"
                OAuthFlowResult.Stored -> "OAuth 授权成功，令牌已安全保存。"
                OAuthFlowResult.StateMismatch -> "OAuth 回调 state 不匹配；请重新授权。"
                OAuthFlowResult.ProviderRejected -> "OAuth 提供方拒绝了授权。"
                OAuthFlowResult.InvalidCallback -> "OAuth 回调无效或已处理。"
                OAuthFlowResult.TokenExchangeFailed -> "OAuth token exchange 失败；请检查端点和客户端配置。"
                OAuthFlowResult.SecureStoreFailed -> "OAuth 令牌无法安全写入设备。"
                null -> null
            }
        }
    }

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
        formItem(headlineContent = { Text(if (selected == null) "添加提供方" else "编辑当前提供方") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected == null) {
                    Text("选择协议", style = MaterialTheme.typography.labelMedium)
                    ProviderProtocol.entries.forEach { option ->
                        val label = option.displayLabel()
                        TextButton(enabled = interactionEnabled, onClick = {
                            if (protocol != option) {
                                protocol = option
                                baseUrl = option.defaultEndpoint()
                                name = label
                                apiKey = ""
                                modelId = ""
                            }
                        }) { Text(if (protocol == option) "✓ $label" else label) }
                    }
                } else Text(protocol.displayLabel(), style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    baseUrl, { baseUrl = it }, label = { Text("Base URL") }, singleLine = true,
                    supportingText = { Text("HTTPS 或你自行配置的局域网 HTTP 服务") }, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(modelId, { modelId = it }, label = { Text("模型 ID") }, singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    customBodyJson, { customBodyJson = it },
                    label = { Text("模型自定义请求体（JSON 对象）") },
                    supportingText = { Text("与助手设置递归合并；同名字段以模型值为准。") },
                    enabled = interactionEnabled && !loadFailed,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (selected != null) {
                    ProviderModelDiscoveryPanel(
                        profile = selected.copy(name = name, baseUrl = baseUrl, modelId = modelId, protocol = protocol),
                        discovery = modelDiscovery,
                        onModelSelected = { modelId = it },
                        enabled = interactionEnabled && !loadFailed,
                    )
                }
                OutlinedTextField(
                    apiKey, { apiKey = it }, label = { Text("API Key") }, singleLine = true,
                    supportingText = { Text(if (configuredKey) "已存入 Keychain；留空保留现有密钥" else "密钥仅写入 Apple Keychain") },
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled && !loadFailed,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("自定义 HTTP Headers", style = MaterialTheme.typography.titleSmall)
                Text("Header 名称保存在提供方配置中；Header 值只写入 Keychain。已有值留空即可保留。")
                customHeaders.forEachIndexed { index, header ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = header.name,
                                onValueChange = { updated ->
                                    customHeaders = customHeaders.toMutableList().also {
                                        it[index] = it[index].copy(name = updated)
                                    }
                                },
                                label = { Text("Header 名称") },
                                singleLine = true,
                                enabled = interactionEnabled && !loadFailed,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                enabled = interactionEnabled && !loadFailed,
                                onClick = { customHeaders = customHeaders.filterIndexed { rowIndex, _ -> rowIndex != index } },
                            ) { Text("删除") }
                        }
                        OutlinedTextField(
                            value = header.value,
                            onValueChange = { updated ->
                                customHeaders = customHeaders.toMutableList().also {
                                    it[index] = it[index].copy(value = updated)
                                }
                            },
                            label = { Text("Header 值") },
                            supportingText = {
                                Text(
                                    if (header.hasStoredValue &&
                                        header.originalName?.equals(header.name.trim(), ignoreCase = true) == true
                                    ) {
                                        "已保存到 Keychain；留空保留现有值"
                                    } else {
                                        "值只保存到 Keychain"
                                    },
                                )
                            },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            enabled = interactionEnabled && !loadFailed,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                TextButton(
                    enabled = interactionEnabled && !loadFailed,
                    onClick = { customHeaders = customHeaders + ProviderHeaderDraft() },
                ) { Text("＋ 添加 Header") }
                Text("OAuth 2.0（Authorization Code + PKCE）", style = MaterialTheme.typography.titleSmall)
                Text("回调 URI 必须与 OAuth 应用注册值一致。iOS 已注册 rikkahub://；客户端密钥和返回令牌只存入 Keychain。")
                OutlinedTextField(
                    authorizationEndpoint, { authorizationEndpoint = it }, label = { Text("Authorization endpoint") },
                    singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    tokenEndpoint, { tokenEndpoint = it }, label = { Text("Token endpoint") },
                    singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    oauthClientId, { oauthClientId = it }, label = { Text("OAuth Client ID") },
                    singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                val redirectUriCheck = checkOAuthRedirectUri(oauthRedirectUri)
                OutlinedTextField(
                    oauthRedirectUri, { oauthRedirectUri = it }, label = { Text("Redirect URI") },
                    singleLine = true,
                    isError = redirectUriCheck is OAuthRedirectUriCheck.Invalid,
                    supportingText = {
                        Text(
                            when (redirectUriCheck) {
                                OAuthRedirectUriCheck.Empty -> "示例：rikkahub://oauth/callback"
                                else -> redirectUriCheck.setupMessage().orEmpty()
                            },
                        )
                    },
                    enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    oauthScope, { oauthScope = it }, label = { Text("Scopes（空格分隔）") },
                    singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    oauthResources, { oauthResources = it }, label = { Text("Resource 参数（逗号分隔，可选）") },
                    singleLine = true, enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    oauthClientSecret, { oauthClientSecret = it }, label = { Text("OAuth Client Secret（可选）") },
                    singleLine = true,
                    supportingText = { Text(if (configuredOAuthSecret) "已存入 Keychain；留空保留现有值" else "仅存入 Apple Keychain") },
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled && !loadFailed, modifier = Modifier.fillMaxWidth(),
                )
                val endpoint = baseUrl.trim()
                if ((selected == null || endpoint == selected.baseUrl) && repository.isSafeBaseUrl(endpoint)) {
                    val preview = selected ?: OpenAiCompatibleProfile("preview", "", endpoint, "", protocol = protocol)
                    val credentials = remember(preview, apiKey, vault) {
                        val draftKey = apiKey.takeIf { it.isNotBlank() }
                        object : CredentialVault by vault {
                            override fun getSecret(providerId: String, credentialName: String): String? {
                                if (credentialName == "apiKey" && draftKey != null) return draftKey
                                return if (selected == null) null else vault.getSecret(providerId, credentialName)
                            }
                        }
                    }
                    val discovery = remember(client, credentials) { OpenAiCompatibleModelDiscovery(client, credentials) }
                    androidx.compose.runtime.key(preview, configuredKey, credentials) {
                        ProviderModelDiscoveryPanel(
                            profile = preview.copy(name = name, modelId = modelId),
                            discovery = discovery,
                            onModelSelected = { modelId = it },
                            enabled = interactionEnabled && !loadFailed,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = interactionEnabled && !loadFailed && name.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank(),
                        onClick = {
                            if (selected != null && baseUrl.trim() != selected.baseUrl &&
                                (configuredKey || selected.customHeaderNames.isNotEmpty())) {
                                status = "为保护现有密钥，请为新地址添加独立提供方。"
                                return@Button
                            }
                            val headerValues = when (val validation = validateProviderHeaderDrafts(customHeaders)) {
                                is ProviderHeaderValidation.Invalid -> {
                                    status = validation.message
                                    return@Button
                                }
                                is ProviderHeaderValidation.Valid -> validation.headers
                            }
                            val parsedCustomBody = runCatching { Json.parseToJsonElement(customBodyJson).jsonObject }.getOrNull()
                            if (parsedCustomBody == null) {
                                status = "模型自定义请求体必须是有效的 JSON 对象。"
                                return@Button
                            }
                            val hasOAuthDraft = authorizationEndpoint.isNotBlank() || tokenEndpoint.isNotBlank() ||
                                oauthClientId.isNotBlank() || oauthScope.isNotBlank() || oauthResources.isNotBlank() ||
                                oauthClientSecret.isNotBlank() || selected?.oauth != null
                            if (hasOAuthDraft && redirectUriCheck !is OAuthRedirectUriCheck.Valid) {
                                status = redirectUriCheck.setupMessage() ?: "OAuth 回调 URI 无效。"
                                return@Button
                            }
                            val id = selected?.id ?: Uuid.random().toString()
                            val secretUpdates = linkedMapOf<String, String>()
                            apiKey.takeIf(String::isNotBlank)?.let { secretUpdates["apiKey"] = it }
                            oauthClientSecret.takeIf(String::isNotBlank)?.let { secretUpdates["oauthClientSecret"] = it }
                            headerValues.secretValues.forEach { (headerName, value) ->
                                secretUpdates["header:$headerName"] = value
                            }
                            val previousSecrets = secretUpdates.keys.associateWith { vault.getSecret(id, it) }
                            val attemptedSecrets = mutableListOf<String>()
                            for ((credentialName, value) in secretUpdates) {
                                attemptedSecrets += credentialName
                                if (!vault.setSecret(id, credentialName, value)) {
                                    val rollbackFailed = rollbackProviderSecrets(vault, id, previousSecrets, attemptedSecrets)
                                    status = if (rollbackFailed) {
                                        "Keychain 保存失败，且部分密钥回滚未完成；设置未提交。"
                                    } else {
                                        "Keychain 保存失败，设置未提交。"
                                    }
                                    return@Button
                                }
                            }
                            val oauth = if (hasOAuthDraft) OAuthClientConfig(
                                authorizationEndpoint = authorizationEndpoint.trim(),
                                tokenEndpoint = tokenEndpoint.trim(),
                                clientId = oauthClientId.trim(),
                                redirectUri = oauthRedirectUri.trim(),
                                scope = oauthScope.trim().takeIf(String::isNotEmpty),
                                resources = oauthResources.split(',').map(String::trim).filter(String::isNotEmpty),
                                authorizationParameters = selected?.oauth?.authorizationParameters.orEmpty(),
                            ) else null
                            val oauthIdentityChanged = selected?.oauth != null && selected.oauth != oauth
                            val next = catalog.copy(
                                profiles = catalog.profiles.filterNot { it.id == id } +
                                    OpenAiCompatibleProfile(
                                        id, name.trim(), baseUrl.trim(), modelId.trim(), headerValues.names, protocol, oauth,
                                        parsedCustomBody,
                                    ),
                                activeProfileId = id,
                            )
                            if (repository.save(next)) {
                                val oauthCleanupFailed = oauthIdentityChanged && !OAuthCredentialVaultStore(vault).clear(id)
                                onSaved(next)
                                configuredKey = configuredKey || apiKey.isNotBlank()
                                configuredOAuthSecret = configuredOAuthSecret || oauthClientSecret.isNotBlank()
                                val removedHeaderNames = selected?.customHeaderNames.orEmpty().filterNot { it in headerValues.names }
                                var cleanupFailed = false
                                removedHeaderNames.forEach { headerName ->
                                    val credentialName = "header:$headerName"
                                    if (vault.getSecret(id, credentialName) != null &&
                                        !vault.removeSecret(id, credentialName) && vault.getSecret(id, credentialName) != null
                                    ) cleanupFailed = true
                                }
                                apiKey = ""
                                oauthClientSecret = ""
                                customHeaders = headerValues.names.map { headerName ->
                                    ProviderHeaderDraft(
                                        name = headerName,
                                        originalName = headerName,
                                        hasStoredValue = vault.getSecret(id, "header:$headerName") != null,
                                    )
                                } + ProviderHeaderDraft()
                                status = when {
                                    oauthCleanupFailed -> "提供方已保存；OAuth 配置变化后旧令牌清理未完成。"
                                    cleanupFailed -> {
                                    "提供方已保存；已删除 Header 的 Keychain 清理未完成。"
                                    }
                                    else -> "提供方已保存并启用。"
                                }
                            } else {
                                val rollbackFailed = rollbackProviderSecrets(vault, id, previousSecrets, attemptedSecrets)
                                status = if (rollbackFailed) {
                                    "提供方设置未保存，且部分 Keychain 回滚未完成。"
                                } else {
                                    "提供方设置无效或无法写入设备。"
                                }
                            }
                        },
                    ) { Text("保存并使用") }
                    if (selected != null) {
                        TextButton(
                            enabled = interactionEnabled && !loadFailed && !oauthSessionPending,
                            onClick = { confirmDeleteProfile = true },
                        ) { Text("删除此提供方…") }
                    }
                    if (selected != null && configuredKey) {
                        TextButton(onClick = {
                            if (vault.removeSecret(selected.id, "apiKey")) {
                                configuredKey = false
                                status = "密钥已从 Keychain 删除。"
                            } else status = "Keychain 删除失败。"
                        }, enabled = interactionEnabled) { Text("删除密钥") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = canStartProviderOAuth(
                            savedConfig = selected?.oauth,
                            authorizationEndpoint = authorizationEndpoint,
                            tokenEndpoint = tokenEndpoint,
                            clientId = oauthClientId,
                            redirectUri = oauthRedirectUri,
                            scope = oauthScope,
                            resources = oauthResources,
                            redirectUriValid = redirectUriCheck is OAuthRedirectUriCheck.Valid,
                            interactionEnabled = interactionEnabled,
                            loadFailed = loadFailed,
                            pending = oauthSessionPending,
                        ),
                        onClick = {
                            val profile = selected ?: return@Button
                            val oauth = profile.oauth ?: return@Button
                            try {
                                val flow = oauthCoordinator.begin(
                                    OAuthFlowRequest(
                                        providerId = profile.id,
                                        authorizationEndpoint = oauth.authorizationEndpoint,
                                        tokenEndpoint = oauth.tokenEndpoint,
                                        clientId = oauth.clientId,
                                        redirectUri = oauth.redirectUri,
                                        scope = oauth.scope,
                                        clientSecret = vault.getSecret(profile.id, "oauthClientSecret"),
                                        resources = oauth.resources,
                                        additionalParameters = oauth.authorizationParameters,
                                    ),
                                )
                                check(oauthRegistry.register(flow)) { "无法安全保存待处理的授权事务。" }
                                uriHandler.openUri(flow.authorizationUrl)
                                oauthPending = true
                                status = "已打开系统浏览器；完成授权后会自动保存令牌。"
                            } catch (_: Exception) {
                                oauthRegistry.clear()
                                oauthPending = false
                                status = "无法启动 OAuth 授权；请检查端点和回调配置。"
                            }
                        },
                    ) { Text("开始 OAuth 授权") }
                    val selectedOAuth = selected?.oauth
                    if (selectedOAuth != null && !oauthSessionPending &&
                        (authorizationEndpoint.trim() != selectedOAuth.authorizationEndpoint ||
                            tokenEndpoint.trim() != selectedOAuth.tokenEndpoint ||
                            oauthClientId.trim() != selectedOAuth.clientId ||
                            oauthRedirectUri.trim() != selectedOAuth.redirectUri ||
                            oauthScope.trim().takeIf(String::isNotEmpty) != selectedOAuth.scope ||
                            oauthResources.split(',').map(String::trim).filter(String::isNotEmpty) != selectedOAuth.resources)
                    ) {
                        Text("OAuth 配置有未保存更改；先点击“保存并使用”再开始授权。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (oauthSessionPending) {
                        Text("授权进行中；请完成或取消当前授权后再重新开始。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (oauthSessionPending) {
                        TextButton(
                            enabled = interactionEnabled,
                            onClick = { oauthRegistry.cancel() },
                        ) { Text("取消授权") }
                    }
                    if (selected != null && configuredOAuthSecret) {
                        TextButton(
                            enabled = interactionEnabled,
                            onClick = {
                                if (vault.removeSecret(selected.id, "oauthClientSecret")) {
                                    configuredOAuthSecret = false
                                    status = "OAuth 客户端密钥已从 Keychain 删除。"
                                } else status = "OAuth 客户端密钥删除失败。"
                            },
                        ) { Text("删除 OAuth 客户端密钥") }
                    }
                    if (selected?.oauth != null) {
                        TextButton(
                            enabled = interactionEnabled && !oauthSessionPending,
                            onClick = { confirmDisconnectOAuth = true },
                        ) { Text("断开 OAuth 授权") }
                    }
                }
                status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
    CardGroup(title = { Text("网页搜索") }) {
        formItem(headlineContent = { Text("搜索服务优先项") }) {
            Column {
                Text("可指定助手 search_web / scrape_web 使用哪个已配置服务。默认按 Exa、Brave、Tavily、智谱、DeepSeek、Jina、Metaso、Doubao、Bocha、Firecrawl、LinkUp、Perplexity、Kimi、Serper、RikkaHub、Grok、SearXNG、Bing 顺序选择。Bing 无需 API Key。")
                val configuredProviders = listOfNotNull(
                    "exa".takeIf { exaKeyConfigured }?.let { it to "Exa" },
                    "brave".takeIf { braveKeyConfigured }?.let { it to "Brave Search" },
                    "tavily".takeIf { tavilyKeyConfigured }?.let { it to "Tavily" },
                    "zhipu".takeIf { zhipuKeyConfigured }?.let { it to "智谱" },
                    "deepseek".takeIf { deepSeekKeyConfigured }?.let { it to "DeepSeek" },
                    "jina".takeIf { jinaKeyConfigured }?.let { it to "Jina" },
                    "metaso".takeIf { metasoKeyConfigured }?.let { it to "秘塔搜索" },
                    "doubao".takeIf { doubaoKeyConfigured }?.let { it to "Doubao" },
                    "bocha".takeIf { bochaKeyConfigured }?.let { it to "Bocha" },
                    "firecrawl".takeIf { firecrawlKeyConfigured }?.let { it to "Firecrawl" },
                    "linkup".takeIf { linkUpKeyConfigured }?.let { it to "LinkUp" },
                    "perplexity".takeIf { perplexityKeyConfigured }?.let { it to "Perplexity" },
                    "kimi".takeIf { kimiKeyConfigured }?.let { it to "Kimi Search" },
                    "serper".takeIf { serperKeyConfigured }?.let { it to "Serper" },
                    "rikkahub".takeIf { rikkaHubKeyConfigured }?.let { it to "RikkaHub" },
                    "grok".takeIf { grokKeyConfigured }?.let { it to "Grok" },
                    "searxng".takeIf { searxConfigured }?.let { it to "SearXNG" },
                )
                (listOf(null to "自动", "bing" to "Bing") + configuredProviders).forEach { (id, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = preferredSearchProvider == id,
                            enabled = interactionEnabled,
                            onClick = {
                                val saved = if (id == null) {
                                    vault.removeSecret(SEARCH_PREFERENCE_CREDENTIAL_ID, SEARCH_PREFERENCE_CREDENTIAL_KEY) ||
                                        vault.getSecret(SEARCH_PREFERENCE_CREDENTIAL_ID, SEARCH_PREFERENCE_CREDENTIAL_KEY) == null
                                } else {
                                    vault.setSecret(SEARCH_PREFERENCE_CREDENTIAL_ID, SEARCH_PREFERENCE_CREDENTIAL_KEY, id)
                                }
                                if (saved) {
                                    preferredSearchProvider = id
                                    onSearchProviderSelected(id)
                                }
                            },
                        )
                        Text(label)
                    }
                }
            }
        }
        formItem(headlineContent = { Text("Exa API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("密钥仅保存在 Apple Keychain，用于助手启用网页搜索后的 search_web 和 scrape_web 工具。")
                OutlinedTextField(
                    value = exaApiKey,
                    onValueChange = { exaApiKey = it },
                    label = { Text("Exa API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && exaApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(EXA_CREDENTIAL_ID, EXA_API_KEY_CREDENTIAL, exaApiKey.trim())) {
                            exaApiKey = ""
                            exaKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (exaKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(EXA_CREDENTIAL_ID, EXA_API_KEY_CREDENTIAL)) {
                            exaApiKey = ""
                            exaKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (exaKeyConfigured) "Exa 已配置" else "未配置 Exa 密钥")
            }
        }
        formItem(headlineContent = { Text("Brave Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("未配置 Exa 密钥时，助手的 search_web 工具可使用 Brave Search。密钥仅保存在安全凭据库中。")
                OutlinedTextField(
                    value = braveApiKey,
                    onValueChange = { braveApiKey = it },
                    label = { Text("Brave Search API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && braveApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(BRAVE_CREDENTIAL_ID, BRAVE_API_KEY_CREDENTIAL, braveApiKey.trim())) {
                            braveApiKey = ""
                            braveKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (braveKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(BRAVE_CREDENTIAL_ID, BRAVE_API_KEY_CREDENTIAL)) {
                            braveApiKey = ""
                            braveKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (braveKeyConfigured) "Brave Search 已配置" else "未配置 Brave Search 密钥")
            }
        }
        formItem(headlineContent = { Text("Tavily API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("未配置 Exa 或 Brave 密钥时，助手的 search_web 工具可使用 Tavily。密钥仅保存在安全凭据库中。")
                OutlinedTextField(
                    value = tavilyApiKey,
                    onValueChange = { tavilyApiKey = it },
                    label = { Text("Tavily API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && tavilyApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(TAVILY_CREDENTIAL_ID, TAVILY_API_KEY_CREDENTIAL, tavilyApiKey.trim())) {
                            tavilyApiKey = ""
                            tavilyKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (tavilyKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(TAVILY_CREDENTIAL_ID, TAVILY_API_KEY_CREDENTIAL)) {
                            tavilyApiKey = ""
                            tavilyKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (tavilyKeyConfigured) "Tavily 已配置" else "未配置 Tavily 密钥")
            }
        }
        formItem(headlineContent = { Text("智谱 Web Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("智谱 Search 使用 search_std 引擎。密钥仅保存到 Apple Keychain，并用于助手启用网页搜索后的 search_web 工具。")
                OutlinedTextField(
                    value = zhipuApiKey,
                    onValueChange = { zhipuApiKey = it },
                    label = { Text("智谱 API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && zhipuApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(ZHIPU_CREDENTIAL_ID, ZHIPU_API_KEY_CREDENTIAL, zhipuApiKey.trim())) {
                            zhipuApiKey = ""
                            zhipuKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (zhipuKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(ZHIPU_CREDENTIAL_ID, ZHIPU_API_KEY_CREDENTIAL)) {
                            zhipuApiKey = ""
                            zhipuKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (zhipuKeyConfigured) "智谱已配置" else "未配置智谱密钥")
            }
        }
        formItem(headlineContent = { Text("DeepSeek Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("DeepSeek Search 与 fetch 服务用于助手启用网页搜索后的 search_web 和 scrape_web。密钥仅保存在 Apple Keychain。")
                OutlinedTextField(
                    value = deepSeekApiKey,
                    onValueChange = { deepSeekApiKey = it },
                    label = { Text("DeepSeek API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && deepSeekApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(DEEPSEEK_CREDENTIAL_ID, DEEPSEEK_API_KEY_CREDENTIAL, deepSeekApiKey.trim())) {
                            deepSeekApiKey = ""
                            deepSeekKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (deepSeekKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(DEEPSEEK_CREDENTIAL_ID, DEEPSEEK_API_KEY_CREDENTIAL)) {
                            deepSeekApiKey = ""
                            deepSeekKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (deepSeekKeyConfigured) "DeepSeek 已配置" else "未配置 DeepSeek 密钥")
            }
        }
        formItem(headlineContent = { Text("Jina 搜索和阅读地址") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("可配置 Jina Search 和 Reader 的 HTTPS 地址；留空使用官方默认地址。地址作为普通设置保存在本机偏好中，API Key 单独保存在安全凭据库。")
                OutlinedTextField(
                    value = jinaSearchUrlDraft,
                    onValueChange = { jinaSearchUrlDraft = it },
                    label = { Text("Jina Search URL") },
                    placeholder = { Text(JINA_DEFAULT_SEARCH_URL) },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = jinaScrapeUrlDraft,
                    onValueChange = { jinaScrapeUrlDraft = it },
                    label = { Text("Jina Reader URL") },
                    placeholder = { Text(JINA_DEFAULT_SCRAPE_URL) },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("只接受 HTTPS 地址；查询凭据不会发送到 HTTP 地址。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = interactionEnabled && isValidOptionalJinaEndpoint(jinaSearchUrlDraft) && isValidOptionalJinaEndpoint(jinaScrapeUrlDraft),
                        onClick = {
                            searchPreferenceStore.putString(JINA_SEARCH_URL_KEY, jinaSearchUrlDraft.trim())
                            searchPreferenceStore.putString(JINA_SCRAPE_URL_KEY, jinaScrapeUrlDraft.trim())
                            onSearchCredentialChanged()
                        },
                    ) { Text("保存地址") }
                    TextButton(enabled = interactionEnabled, onClick = {
                        jinaSearchUrlDraft = ""
                        jinaScrapeUrlDraft = ""
                        searchPreferenceStore.putString(JINA_SEARCH_URL_KEY, "")
                        searchPreferenceStore.putString(JINA_SCRAPE_URL_KEY, "")
                        onSearchCredentialChanged()
                    }) { Text("恢复官方地址") }
                }
            }
        }
        formItem(headlineContent = { Text("Jina API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Jina Search 和 Reader 使用同一 API Key。密钥仅保存在 Apple Keychain。")
                OutlinedTextField(
                    value = jinaApiKey,
                    onValueChange = { jinaApiKey = it },
                    label = { Text("Jina API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && jinaApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(JINA_CREDENTIAL_ID, JINA_API_KEY_CREDENTIAL, jinaApiKey.trim())) {
                            jinaApiKey = ""
                            jinaKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (jinaKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(JINA_CREDENTIAL_ID, JINA_API_KEY_CREDENTIAL)) {
                            jinaApiKey = ""
                            jinaKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (jinaKeyConfigured) "Jina 已配置" else "未配置 Jina 密钥")
            }
        }
        formItem(headlineContent = { Text("秘塔搜索 API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Metaso 搜索 API Key 仅保存在 Apple Keychain，用于 search_web。Metaso 不提供 scrape_web。")
                OutlinedTextField(
                    value = metasoApiKey,
                    onValueChange = { metasoApiKey = it },
                    label = { Text("Metaso API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && metasoApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(METASO_CREDENTIAL_ID, METASO_API_KEY_CREDENTIAL, metasoApiKey.trim())) {
                            metasoApiKey = ""
                            metasoKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (metasoKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(METASO_CREDENTIAL_ID, METASO_API_KEY_CREDENTIAL)) {
                            metasoApiKey = ""
                            metasoKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (metasoKeyConfigured) "秘塔搜索已配置" else "未配置 Metaso 密钥")
            }
        }
        formItem(headlineContent = { Text("Doubao Search API Key 和模式") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Doubao Search API Key 仅保存在 Apple Keychain。GLOBAL 使用 global_search；CUSTOM 使用 web_search。")
                OutlinedTextField(
                    value = doubaoApiKey,
                    onValueChange = { doubaoApiKey = it },
                    label = { Text("Doubao API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = doubaoModeDraft == "custom", enabled = interactionEnabled, onClick = { doubaoModeDraft = "custom" })
                    Text("Custom")
                    RadioButton(selected = doubaoModeDraft == "global", enabled = interactionEnabled, onClick = { doubaoModeDraft = "global" })
                    Text("Global")
                    TextButton(enabled = interactionEnabled, onClick = {
                        searchPreferenceStore.putString(DOUBAO_MODE_KEY, doubaoModeDraft)
                        onSearchCredentialChanged()
                    }) { Text("保存模式") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && doubaoApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(DOUBAO_CREDENTIAL_ID, DOUBAO_API_KEY_CREDENTIAL, doubaoApiKey.trim())) {
                            doubaoApiKey = ""
                            doubaoKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存密钥") }
                    if (doubaoKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(DOUBAO_CREDENTIAL_ID, DOUBAO_API_KEY_CREDENTIAL)) {
                            doubaoApiKey = ""
                            doubaoKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (doubaoKeyConfigured) "Doubao 已配置" else "未配置 Doubao 密钥")
            }
        }
        formItem(headlineContent = { Text("Bocha Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Bocha API Key 仅保存在 Apple Keychain；结果摘要开关作为普通设置保存在本机偏好中。")
                OutlinedTextField(
                    value = bochaApiKey,
                    onValueChange = { bochaApiKey = it },
                    label = { Text("Bocha API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("包含摘要", modifier = Modifier.weight(1f))
                    Switch(checked = bochaSummaryDraft, enabled = interactionEnabled, onCheckedChange = { value ->
                        bochaSummaryDraft = value
                        searchPreferenceStore.putString(BOCHA_SUMMARY_KEY, value.toString())
                        onSearchCredentialChanged()
                    })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && bochaApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(BOCHA_CREDENTIAL_ID, BOCHA_API_KEY_CREDENTIAL, bochaApiKey.trim())) {
                            bochaApiKey = ""
                            bochaKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (bochaKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(BOCHA_CREDENTIAL_ID, BOCHA_API_KEY_CREDENTIAL)) {
                            bochaApiKey = ""
                            bochaKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (bochaKeyConfigured) "Bocha 已配置" else "未配置 Bocha 密钥")
            }
        }
        formItem(headlineContent = { Text("Firecrawl Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Firecrawl API Key 仅保存在 Apple Keychain。search_web 的来源和分类参数由工具调用提供。")
                OutlinedTextField(
                    value = firecrawlApiKey,
                    onValueChange = { firecrawlApiKey = it },
                    label = { Text("Firecrawl API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && firecrawlApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(FIRECRAWL_CREDENTIAL_ID, FIRECRAWL_API_KEY_CREDENTIAL, firecrawlApiKey.trim())) {
                            firecrawlApiKey = ""
                            firecrawlKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (firecrawlKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(FIRECRAWL_CREDENTIAL_ID, FIRECRAWL_API_KEY_CREDENTIAL)) {
                            firecrawlApiKey = ""
                            firecrawlKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (firecrawlKeyConfigured) "Firecrawl 已配置" else "未配置 Firecrawl 密钥")
            }
        }
        formItem(headlineContent = { Text("LinkUp Search API Key 和深度") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LinkUp API Key 仅保存在 Apple Keychain；搜索深度作为普通设置保存在本机偏好中。")
                OutlinedTextField(
                    value = linkUpApiKey,
                    onValueChange = { linkUpApiKey = it },
                    label = { Text("LinkUp API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("standard" to "Standard", "deep" to "Deep").forEach { (value, label) ->
                        FilterChip(
                            selected = linkUpDepthDraft == value,
                            enabled = interactionEnabled,
                            onClick = {
                                linkUpDepthDraft = value
                                searchPreferenceStore.putString(LINKUP_DEPTH_KEY, value)
                                onSearchCredentialChanged()
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && linkUpApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(LINKUP_CREDENTIAL_ID, LINKUP_API_KEY_CREDENTIAL, linkUpApiKey.trim())) {
                            linkUpApiKey = ""
                            linkUpKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (linkUpKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(LINKUP_CREDENTIAL_ID, LINKUP_API_KEY_CREDENTIAL)) {
                            linkUpApiKey = ""
                            linkUpKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (linkUpKeyConfigured) "LinkUp 已配置" else "未配置 LinkUp 密钥")
            }
        }
        formItem(headlineContent = { Text("Perplexity Search API Key 和结果 Token 限制") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Perplexity API Key 仅保存在 Apple Keychain；Token 限制作为普通设置保存在本机偏好。留空时使用服务默认值。")
                OutlinedTextField(
                    value = perplexityApiKey,
                    onValueChange = { perplexityApiKey = it },
                    label = { Text("Perplexity API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = perplexityMaxTokensDraft,
                    onValueChange = { perplexityMaxTokensDraft = it.filter(Char::isDigit) },
                    label = { Text("最大 Token 数（可选）") },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = perplexityMaxTokensPerPageDraft,
                    onValueChange = { perplexityMaxTokensPerPageDraft = it.filter(Char::isDigit) },
                    label = { Text("每页最大 Token 数（可选）") },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    enabled = interactionEnabled && isValidOptionalPositiveInt(perplexityMaxTokensDraft) && isValidOptionalPositiveInt(perplexityMaxTokensPerPageDraft),
                    onClick = {
                        searchPreferenceStore.putString(PERPLEXITY_MAX_TOKENS_KEY, perplexityMaxTokensDraft.trim())
                        searchPreferenceStore.putString(PERPLEXITY_MAX_TOKENS_PER_PAGE_KEY, perplexityMaxTokensPerPageDraft.trim())
                        onSearchCredentialChanged()
                    },
                ) { Text("保存 Token 限制") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && perplexityApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(PERPLEXITY_CREDENTIAL_ID, PERPLEXITY_API_KEY_CREDENTIAL, perplexityApiKey.trim())) {
                            perplexityApiKey = ""
                            perplexityKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (perplexityKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(PERPLEXITY_CREDENTIAL_ID, PERPLEXITY_API_KEY_CREDENTIAL)) {
                            perplexityApiKey = ""
                            perplexityKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (perplexityKeyConfigured) "Perplexity 已配置" else "未配置 Perplexity 密钥")
            }
        }
        formItem(headlineContent = { Text("Kimi Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("未配置 Exa、Brave 或 Tavily 密钥时，助手的 search_web 和 scrape_web 工具可使用 Kimi Search。密钥仅保存在 Apple Keychain。")
                OutlinedTextField(
                    value = kimiApiKey,
                    onValueChange = { kimiApiKey = it },
                    label = { Text("Kimi Search API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && kimiApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(KIMI_CREDENTIAL_ID, KIMI_API_KEY_CREDENTIAL, kimiApiKey.trim())) {
                            kimiApiKey = ""
                            kimiKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (kimiKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(KIMI_CREDENTIAL_ID, KIMI_API_KEY_CREDENTIAL)) {
                            kimiApiKey = ""
                            kimiKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (kimiKeyConfigured) "Kimi Search 已配置" else "未配置 Kimi Search 密钥")
            }
        }
        formItem(headlineContent = { Text("Serper API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Serper 使用 Google Search API。密钥仅保存在 Apple Keychain，并用于助手启用网页搜索后的 search_web 工具。")
                OutlinedTextField(
                    value = serperApiKey,
                    onValueChange = { serperApiKey = it },
                    label = { Text("Serper API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && serperApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(SERPER_CREDENTIAL_ID, SERPER_API_KEY_CREDENTIAL, serperApiKey.trim())) {
                            serperApiKey = ""
                            serperKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (serperKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(SERPER_CREDENTIAL_ID, SERPER_API_KEY_CREDENTIAL)) {
                            serperApiKey = ""
                            serperKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (serperKeyConfigured) "Serper 已配置" else "未配置 Serper 密钥")
            }
        }
        formItem(headlineContent = { Text("RikkaHub Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("RikkaHub 联网搜索通过官方 sourced-answer API 提供答案和来源链接；密钥仅保存在 Apple Keychain。该服务不提供网页抓取。")
                OutlinedTextField(
                    value = rikkaHubApiKey,
                    onValueChange = { rikkaHubApiKey = it },
                    label = { Text("RikkaHub Search API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && rikkaHubApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(RIKKAHUB_SEARCH_CREDENTIAL_ID, RIKKAHUB_SEARCH_API_KEY_CREDENTIAL, rikkaHubApiKey.trim())) {
                            rikkaHubApiKey = ""
                            rikkaHubKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (rikkaHubKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(RIKKAHUB_SEARCH_CREDENTIAL_ID, RIKKAHUB_SEARCH_API_KEY_CREDENTIAL)) {
                            rikkaHubApiKey = ""
                            rikkaHubKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (rikkaHubKeyConfigured) "RikkaHub Search 已配置" else "未配置 RikkaHub Search 密钥")
            }
        }
        formItem(headlineContent = { Text("Grok Search API Key") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Grok 使用 xAI Responses API 的 web_search 与 x_search 工具。密钥仅保存在 Apple Keychain；模型、提示词和端点保存在平台设置中；此服务不提供网页抓取。")
                OutlinedTextField(
                    value = grokModelDraft,
                    onValueChange = { grokModelDraft = it },
                    label = { Text("Grok 模型") },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = grokEndpointDraft,
                    onValueChange = { grokEndpointDraft = it },
                    label = { Text("Responses API URL") },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = grokSystemPromptDraft,
                    onValueChange = { grokSystemPromptDraft = it },
                    label = { Text("搜索系统提示词") },
                    enabled = interactionEnabled,
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(enabled = interactionEnabled && grokModelDraft.isNotBlank() && grokEndpointDraft.isNotBlank() && grokSystemPromptDraft.isNotBlank(), onClick = {
                    searchPreferenceStore.putString(GROK_MODEL_KEY, grokModelDraft.trim())
                    searchPreferenceStore.putString(GROK_ENDPOINT_KEY, grokEndpointDraft.trim())
                    searchPreferenceStore.putString(GROK_SYSTEM_PROMPT_KEY, grokSystemPromptDraft.trim())
                    onSearchCredentialChanged()
                }) { Text("保存 Grok 设置") }
                OutlinedTextField(
                    value = grokApiKey,
                    onValueChange = { grokApiKey = it },
                    label = { Text("xAI API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = interactionEnabled && grokApiKey.isNotBlank(), onClick = {
                        if (vault.setSecret(GROK_SEARCH_CREDENTIAL_ID, GROK_SEARCH_API_KEY_CREDENTIAL, grokApiKey.trim())) {
                            grokApiKey = ""
                            grokKeyConfigured = true
                            onSearchCredentialChanged()
                        }
                    }) { Text("安全保存") }
                    if (grokKeyConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        if (vault.removeSecret(GROK_SEARCH_CREDENTIAL_ID, GROK_SEARCH_API_KEY_CREDENTIAL)) {
                            grokApiKey = ""
                            grokKeyConfigured = false
                            onSearchCredentialChanged()
                        }
                    }) { Text("删除密钥") }
                }
                Text(if (grokKeyConfigured) "Grok Search 已配置" else "未配置 Grok Search 密钥")
            }
        }
        formItem(headlineContent = { Text("SearXNG 搜索服务") }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("配置自托管 SearXNG 实例。基础地址与可选 Basic Auth 凭据仅保存在 Apple Keychain；仅 HTTPS 地址允许保存认证信息。")
                OutlinedTextField(
                    value = searxUrlDraft,
                    onValueChange = { searxUrlDraft = it },
                    label = { Text("SearXNG 基础地址") },
                    placeholder = { Text("https://search.example.com") },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = searxUsernameDraft,
                    onValueChange = { searxUsernameDraft = it },
                    label = { Text("Basic Auth 用户名（可选）") },
                    singleLine = true,
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = searxPasswordDraft,
                    onValueChange = { searxPasswordDraft = it },
                    label = { Text("Basic Auth 密码（可选）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = interactionEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = interactionEnabled && isValidSearXNGConfiguration(
                            searxUrlDraft,
                            searxUsernameDraft,
                            searxPasswordDraft,
                        ),
                        onClick = {
                            val credentialNames = listOf(
                                SEARXNG_URL_CREDENTIAL,
                                SEARXNG_USERNAME_CREDENTIAL,
                                SEARXNG_PASSWORD_CREDENTIAL,
                            )
                            val previousValues = credentialNames.associateWith { vault.getSecret(SEARXNG_CREDENTIAL_ID, it) }
                            val attempted = mutableListOf<String>()
                            val saved = listOf(
                                SEARXNG_URL_CREDENTIAL to searxUrlDraft.trim().trimEnd('/'),
                                SEARXNG_USERNAME_CREDENTIAL to searxUsernameDraft.trim(),
                                SEARXNG_PASSWORD_CREDENTIAL to searxPasswordDraft,
                            ).all { (name, value) ->
                                attempted += name
                                vault.setSecret(SEARXNG_CREDENTIAL_ID, name, value)
                            }
                            if (saved) {
                                searxPasswordDraft = ""
                                searxConfigured = true
                                searxStatus = "SearXNG 配置已安全保存。"
                                onSearchCredentialChanged()
                            } else {
                                val rolledBack = rollbackProviderSecrets(vault, SEARXNG_CREDENTIAL_ID, previousValues, attempted)
                                searxStatus = if (rolledBack) "SearXNG 配置保存失败；旧配置已恢复。" else "SearXNG 配置保存失败，且旧配置恢复未完成。"
                            }
                        },
                    ) { Text("安全保存") }
                    if (searxConfigured) TextButton(enabled = interactionEnabled, onClick = {
                        val names = listOf(SEARXNG_URL_CREDENTIAL, SEARXNG_USERNAME_CREDENTIAL, SEARXNG_PASSWORD_CREDENTIAL)
                        val removed = names.all { name ->
                            vault.getSecret(SEARXNG_CREDENTIAL_ID, name) == null || vault.removeSecret(SEARXNG_CREDENTIAL_ID, name)
                        }
                        if (removed) {
                            searxUrlDraft = ""
                            searxUsernameDraft = ""
                            searxPasswordDraft = ""
                            searxConfigured = false
                            searxStatus = "SearXNG 配置已删除。"
                            onSearchCredentialChanged()
                        } else {
                            searxStatus = "SearXNG 配置删除失败。"
                        }
                    }) { Text("删除配置") }
                }
                Text(searxStatus ?: if (searxConfigured) "SearXNG 已配置" else "未配置 SearXNG")
            }
        }
    }
    val profileForDisconnect = selected
    val profileForDelete = selected
    if (confirmDeleteProfile && profileForDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteProfile = false },
            title = { Text("删除提供方？") },
            text = {
                Text("将删除“${profileForDelete.name}”及其 API Key、OAuth 客户端密钥和令牌、已登记的自定义 Header 值。此操作无法撤销。")
            },
            confirmButton = {
                Button(enabled = interactionEnabled && !oauthSessionPending, onClick = {
                    when (val result = ProviderProfileDeleteCoordinator.delete(repository, vault, profileForDelete.id)) {
                        is ProviderProfileDeleteResult.Deleted -> {
                            confirmDeleteProfile = false
                            onSaved(result.catalog)
                            status = "提供方及 ${result.removedCredentialCount} 项关联凭据已删除。"
                        }
                        ProviderProfileDeleteResult.NotFound -> {
                            confirmDeleteProfile = false
                            status = "提供方已不存在；请刷新配置后重试。"
                        }
                        is ProviderProfileDeleteResult.Failed -> {
                            confirmDeleteProfile = false
                            status = if (result.rollbackFailed) {
                                "删除失败，部分凭据或配置无法回滚；请立即检查此 Provider 的保存状态。"
                            } else {
                                "删除失败；原提供方配置和凭据已恢复。"
                            }
                        }
                    }
                }) { Text("删除提供方") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteProfile = false }) { Text("取消") }
            },
        )
    }
    if (confirmDisconnectOAuth && profileForDisconnect?.oauth != null) {
        AlertDialog(
            onDismissRequest = { confirmDisconnectOAuth = false },
            title = { Text("断开 OAuth 授权？") },
            text = { Text("将从 Keychain 删除此 Provider 的 access、refresh 和 ID token 等令牌。OAuth 端点、客户端配置和客户端密钥会保留；此操作无法撤销。") },
            confirmButton = {
                Button(enabled = interactionEnabled, onClick = {
                    confirmDisconnectOAuth = false
                    status = if (OAuthCredentialVaultStore(vault).clear(profileForDisconnect.id)) {
                        "OAuth 令牌已从 Keychain 清除；Provider 配置已保留。"
                    } else {
                        "OAuth 令牌清理失败；原令牌已回滚。"
                    }
                }) { Text("清除令牌") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnectOAuth = false }) { Text("取消") }
            },
        )
    }
}

private const val EXA_CREDENTIAL_ID = "exa"
private const val EXA_API_KEY_CREDENTIAL = "apiKey"
private const val BRAVE_CREDENTIAL_ID = "brave-search"
private const val BRAVE_API_KEY_CREDENTIAL = "apiKey"
private const val TAVILY_CREDENTIAL_ID = "tavily"
private const val TAVILY_API_KEY_CREDENTIAL = "apiKey"
private const val KIMI_CREDENTIAL_ID = "kimi-search"
private const val KIMI_API_KEY_CREDENTIAL = "apiKey"
private const val SERPER_CREDENTIAL_ID = "serper-search"
private const val SERPER_API_KEY_CREDENTIAL = "apiKey"
private const val RIKKAHUB_SEARCH_CREDENTIAL_ID = "rikkahub-search"
private const val RIKKAHUB_SEARCH_API_KEY_CREDENTIAL = "apiKey"
private const val GROK_SEARCH_CREDENTIAL_ID = "grok-search"
private const val GROK_SEARCH_API_KEY_CREDENTIAL = "apiKey"
private const val GROK_MODEL_KEY = "search.grok.model"
private const val GROK_ENDPOINT_KEY = "search.grok.endpoint"
private const val GROK_SYSTEM_PROMPT_KEY = "search.grok.systemPrompt"
private const val DEFAULT_GROK_MODEL = "grok-4-1-fast-non-reasoning"
private const val DEFAULT_GROK_ENDPOINT = "https://api.x.ai/v1/responses"
private const val DEFAULT_GROK_SYSTEM_PROMPT = "You are a helpful search assistant. Search the web to find accurate and up-to-date information for the user's query. Provide a comprehensive answer with citations."
private const val ZHIPU_CREDENTIAL_ID = "zhipu-search"
private const val ZHIPU_API_KEY_CREDENTIAL = "apiKey"
private const val DEEPSEEK_CREDENTIAL_ID = "deepseek-search"
private const val DEEPSEEK_API_KEY_CREDENTIAL = "apiKey"
private const val JINA_CREDENTIAL_ID = "jina-search"
private const val JINA_API_KEY_CREDENTIAL = "apiKey"
private const val METASO_CREDENTIAL_ID = "metaso-search"
private const val METASO_API_KEY_CREDENTIAL = "apiKey"
private const val JINA_SEARCH_URL_KEY = "search.jina.searchUrl"
private const val JINA_SCRAPE_URL_KEY = "search.jina.scrapeUrl"
private const val JINA_DEFAULT_SEARCH_URL = "https://s.jina.ai/"
private const val JINA_DEFAULT_SCRAPE_URL = "https://r.jina.ai/"
private const val DOUBAO_CREDENTIAL_ID = "doubao-search"
private const val DOUBAO_API_KEY_CREDENTIAL = "apiKey"
private const val BOCHA_CREDENTIAL_ID = "bocha-search"
private const val BOCHA_API_KEY_CREDENTIAL = "apiKey"
private const val FIRECRAWL_CREDENTIAL_ID = "firecrawl-search"
private const val FIRECRAWL_API_KEY_CREDENTIAL = "apiKey"
private const val LINKUP_CREDENTIAL_ID = "linkup-search"
private const val LINKUP_API_KEY_CREDENTIAL = "apiKey"
private const val PERPLEXITY_CREDENTIAL_ID = "perplexity-search"
private const val PERPLEXITY_API_KEY_CREDENTIAL = "apiKey"
private const val DOUBAO_MODE_KEY = "search.doubao.mode"
private const val DEFAULT_DOUBAO_MODE = "custom"
private const val BOCHA_SUMMARY_KEY = "search.bocha.summary"
private const val LINKUP_DEPTH_KEY = "search.linkup.depth"
private const val DEFAULT_LINKUP_DEPTH = "standard"
private const val PERPLEXITY_MAX_TOKENS_KEY = "search.perplexity.maxTokens"
private const val PERPLEXITY_MAX_TOKENS_PER_PAGE_KEY = "search.perplexity.maxTokensPerPage"

private fun isValidOptionalJinaEndpoint(value: String): Boolean =
    value.isBlank() || validatedJinaEndpoint(value, "") != null

private fun validatedJinaEndpoint(value: String, defaultValue: String): String? {
    val normalized = value.trim().ifEmpty { return defaultValue }
    val parsed = runCatching { URLBuilder(normalized).build() }.getOrNull() ?: return null
    if (parsed.protocol.name != "https" || parsed.host.isBlank()) return null
    if (!parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty() || parsed.fragment.isNotEmpty()) return null
    return normalized
}

private fun isValidOptionalPositiveInt(value: String): Boolean =
    value.isBlank() || value.toIntOrNull()?.let { it > 0 } == true

private fun assistantStringSet(assistant: JsonObject, key: String): Set<String> =
    (assistant[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
private const val SEARCH_PREFERENCE_CREDENTIAL_ID = "search-settings"
private const val SEARCH_PREFERENCE_CREDENTIAL_KEY = "preferredProvider"
private const val SEARXNG_CREDENTIAL_ID = "searxng-search"
private const val SEARXNG_URL_CREDENTIAL = "url"
private const val SEARXNG_USERNAME_CREDENTIAL = "username"
private const val SEARXNG_PASSWORD_CREDENTIAL = "password"

private fun isValidSearXNGConfiguration(baseUrl: String?, username: String, password: String): Boolean {
    val normalizedUrl = baseUrl?.trim()?.trimEnd('/')?.takeIf(String::isNotEmpty) ?: return false
    val parsed = runCatching { URLBuilder(normalizedUrl).build() }.getOrNull() ?: return false
    if (parsed.protocol.name !in setOf("http", "https") || parsed.host.isBlank()) return false
    if (!parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty()) return false
    if (!parsed.parameters.isEmpty() || parsed.fragment.isNotEmpty()) return false
    val hasUsername = username.isNotBlank()
    val hasPassword = password.isNotBlank()
    return if (!hasUsername && !hasPassword) true else hasUsername && hasPassword && parsed.protocol.name == "https"
}

private fun rollbackProviderSecrets(
    vault: CredentialVault,
    providerId: String,
    previousValues: Map<String, String?>,
    attemptedNames: List<String>,
): Boolean {
    var failed = false
    attemptedNames.asReversed().forEach { credentialName ->
        val previous = previousValues[credentialName]
        val current = vault.getSecret(providerId, credentialName)
        if (previous == null) {
            if (current != null && !vault.removeSecret(providerId, credentialName) &&
                vault.getSecret(providerId, credentialName) != null
            ) failed = true
        } else if (current != previous && !vault.setSecret(providerId, credentialName, previous) &&
            vault.getSecret(providerId, credentialName) != previous
        ) {
            failed = true
        }
    }
    return failed
}

@Composable
private fun ChatPanel(
    modifier: Modifier,
    profile: OpenAiCompatibleProfile?,
    snapshot: me.rerere.rikkahub.shared.core.chat.ChatSessionSnapshot,
    session: StreamingChatSession,
    draft: String,
    conversationLoadFailed: Boolean,
    persistenceFailed: Boolean,
    saving: Boolean,
    latexRenderingEnabled: Boolean,
    canExportCapsule: Boolean,
    onDraftChange: (String, String) -> Unit,
    onReasoningLevelChange: (ReasoningLevel) -> Unit,
    onNewConversation: () -> Unit,
    onHistory: () -> Unit,
    onFavorites: () -> Unit,
    onImportCapsule: () -> Unit,
    onExportCapsule: () -> Unit,
    onAssistants: () -> Unit,
    onMcpServers: () -> Unit,
    onSkills: () -> Unit,
    onWorkspace: () -> Unit,
    workspaceEnabled: Boolean,
    onMemory: () -> Unit,
    onForkMessage: (ChatMessage) -> Unit,
    onSetNodeFavorite: (String, Boolean) -> Unit,
    pendingScrollTarget: ChatMessageScrollTarget?,
    onScrollTargetConsumed: (ChatMessageScrollTarget) -> Unit,
    onRecoverLegacyPrimary: () -> Unit,
    conversationRecoveryFailed: Boolean,
    mcpToolDiscoveryWarning: String?,
    pendingMcpPromptImages: List<ChatPart.Image>,
    onPendingMcpPromptImagesChange: (List<ChatPart.Image>) -> Unit,
) {
    val chatId = snapshot.conversation.id
    val latestUserMessageId = latestEditableUserMessageId(snapshot.conversation)
    var pendingAttachments by remember(chatId) { mutableStateOf<List<PickedAttachment>>(emptyList()) }
    var attachmentPickerError by remember(chatId) { mutableStateOf<String?>(null) }
    val cleanupStagedAttachment = rememberStagedAttachmentCleaner()
    val pendingOwner = remember(chatId) { ComposerStagedAttachmentOwner() }
    SideEffect { pendingOwner.pending = pendingAttachments }
    DisposableEffect(pendingOwner) {
        onDispose {
            stagedAttachmentUrisToDelete(pendingOwner.pending, emptyList())
                .forEach { cleanupStagedAttachment(it) }
        }
    }
    var speechError by remember(chatId) { mutableStateOf<SpeechCaptureError?>(null) }
    val chatListState = rememberLazyListState()
    val composerFocusRequester = remember(chatId) { FocusRequester() }
    LaunchedEffect(pendingScrollTarget, chatId, snapshot.conversation.nodes) {
        val target = pendingScrollTarget ?: return@LaunchedEffect
        val index = snapshot.conversation.messageNodeIndex(target) ?: return@LaunchedEffect
        chatListState.animateScrollToItem(index)
        onScrollTargetConsumed(target)
    }
    Column(
        modifier = modifier.chatKeyboardShortcuts(
            onNewConversation = {
                if (!saving && !snapshot.isGenerating && !conversationLoadFailed) onNewConversation()
            },
            onOpenHistory = {
                if (!snapshot.isGenerating && !conversationLoadFailed) onHistory()
            },
            onFocusComposer = { composerFocusRequester.requestFocus() },
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(snapshot.conversation.title.ifBlank { "新对话" }, style = MaterialTheme.typography.titleLarge)
                Text(profile?.let { "${it.name} · ${it.modelId}" } ?: "请先配置模型提供方", style = MaterialTheme.typography.labelMedium)
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = !snapshot.isGenerating && !conversationLoadFailed, onClick = onHistory) { Text("会话") }
                TextButton(enabled = !snapshot.isGenerating && !saving, onClick = onFavorites) { Text("收藏") }
                TextButton(enabled = !snapshot.isGenerating && !saving, onClick = onAssistants) { Text("助手") }
                TextButton(enabled = !snapshot.isGenerating && !saving, onClick = onMcpServers) { Text("MCP") }
                TextButton(enabled = !snapshot.isGenerating && !saving, onClick = onSkills) { Text("Skills") }
                TextButton(enabled = workspaceEnabled && !snapshot.isGenerating && !saving, onClick = onWorkspace) { Text("工作区") }
                TextButton(enabled = !snapshot.isGenerating && !saving, onClick = onMemory) { Text("记忆") }
                TextButton(enabled = !snapshot.isGenerating && !conversationLoadFailed && !saving, onClick = onImportCapsule) { Text("导入") }
                TextButton(enabled = canExportCapsule && !snapshot.isGenerating && !saving, onClick = onExportCapsule) { Text("导出") }
                if (snapshot.isGenerating) {
                    CircularProgressIndicator()
                    TextButton(onClick = session::stop) { Text("停止") }
                }
            }
        }
        ReasoningLevelPicker(
            level = snapshot.conversation.config?.effectiveReasoningLevel ?: ReasoningLevel.AUTO,
            enabled = !snapshot.isGenerating && !saving && !conversationLoadFailed,
            onSelected = onReasoningLevelChange,
        )
        LazyColumn(state = chatListState, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (snapshot.conversation.selectedMessages.isEmpty()) {
                item { Text("通过已配置的模型提供方发送真实 API 请求。", modifier = Modifier.padding(16.dp)) }
            }
            items(snapshot.conversation.nodes, key = MessageNode::id) { node ->
                val message = node.selected
                if (message != null) {
                    MessageCard(
                        message = message,
                        latexRenderingEnabled = latexRenderingEnabled,
                        snapshot = snapshot,
                        session = session,
                        canEdit = message.id == latestUserMessageId,
                        canDelete = !saving && !conversationLoadFailed,
                        canRegenerate = profile != null,
                        onForkMessage = onForkMessage,
                        isFavorite = node.isFavorite,
                        onSetNodeFavorite = { favorite -> onSetNodeFavorite(node.id, favorite) },
                    )
                    if (node.alternatives.size > 1) {
                        MessageBranchControls(
                            selectedIndex = node.selectedIndex,
                            alternativeCount = node.alternatives.size,
                            enabled = !snapshot.isGenerating,
                            onSelectIndex = { session.selectBranch(node.id, it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        if (conversationLoadFailed) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("本地会话文件无法读取，发送已停用以保护现有数据。", color = MaterialTheme.colorScheme.error)
                    if (conversationRecoveryFailed) Text("没有可用备份或恢复写入失败；损坏快照仍已保留。", color = MaterialTheme.colorScheme.error)
                }
                TextButton(enabled = !saving, onClick = onRecoverLegacyPrimary) { Text("尝试恢复会话") }
            }
        }
        mcpToolDiscoveryWarning?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (persistenceFailed) Text("会话保存失败；请检查设备剩余空间后重试。", color = MaterialTheme.colorScheme.error)
        speechError?.let { error ->
            Text(
                when (error) {
                    SpeechCaptureError.PermissionDenied -> "语音权限未授予；可在系统设置中开启后重试。"
                    SpeechCaptureError.RecognitionUnavailable -> "当前设备的语音识别服务不可用。"
                    SpeechCaptureError.RecognitionFailed -> "语音识别失败；请重试或手动输入。"
                },
                color = MaterialTheme.colorScheme.error,
            )
        }
        snapshot.errorMessage?.let { error ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                val canRetry = !snapshot.isGenerating && !saving && !conversationLoadFailed &&
                    profile != null && snapshot.conversation.nodes.lastOrNull()?.selected?.role ==
                    me.rerere.rikkahub.shared.core.chat.ChatRole.ASSISTANT
                TextButton(enabled = canRetry, onClick = { session.regenerateLastAnswer() }) { Text("重试") }
            }
        }
        if (pendingAttachments.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                pendingAttachments.forEachIndexed { index, attachment ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "待发送：${attachment.fileName}",
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = pendingAttachmentAccessibilityLabel(attachment.fileName)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            modifier = Modifier.semantics {
                                contentDescription = removeAttachmentAccessibilityLabel(attachment.fileName)
                            },
                            onClick = {
                                val updated = pendingAttachments.toMutableList().also { it.removeAt(index) }
                                stagedAttachmentUrisToDelete(pendingAttachments, updated).forEach { cleanupStagedAttachment(it) }
                                pendingAttachments = updated
                            },
                        ) {
                            Text("移除")
                        }
                    }
                }
            }
        }
        if (pendingMcpPromptImages.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                pendingMcpPromptImages.forEachIndexed { index, image ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChatImagePreview(
                            uri = image.uri,
                            contentDescription = "MCP Prompt 图片附件 ${index + 1}",
                            modifier = Modifier.weight(1f).heightIn(max = 140.dp),
                        )
                        TextButton(
                            modifier = Modifier.semantics {
                                contentDescription = "移除 MCP Prompt 图片附件 ${index + 1}"
                            },
                            onClick = {
                                onPendingMcpPromptImagesChange(
                                    pendingMcpPromptImages.toMutableList().also { it.removeAt(index) },
                                )
                            },
                        ) { Text("移除") }
                    }
                }
            }
        }
        attachmentPickerError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val agentModeEnabled = snapshot.conversation.config?.agentModeEnabled == true
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            FilterChip(
                selected = agentModeEnabled,
                onClick = {
                    if (!snapshot.isGenerating && !conversationLoadFailed) {
                        val currentConfig = snapshot.conversation.config
                            ?: ConversationConfig(providerId = profile?.id)
                        session.updateConfig(currentConfig.copy(agentModeEnabled = !agentModeEnabled))
                    }
                },
                enabled = !snapshot.isGenerating && !conversationLoadFailed,
                label = { Text(if (agentModeEnabled) "Agent 模式：开启" else "Agent 模式") },
            )
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val canSend = !snapshot.isGenerating && !conversationLoadFailed && profile != null &&
                (draft.isNotBlank() || pendingAttachments.isNotEmpty() || pendingMcpPromptImages.isNotEmpty())
            val sendDraft = {
                val parts = buildUserMessageParts(draft, pendingAttachments) + pendingMcpPromptImages
                if (session.send(parts) != null) {
                    onDraftChange(chatId, "")
                    pendingAttachments = emptyList()
                    onPendingMcpPromptImagesChange(emptyList())
                }
            }
            OutlinedTextField(
                value = draft, onValueChange = { onDraftChange(chatId, it) }, label = { Text("消息") },
                modifier = Modifier.weight(1f).focusRequester(composerFocusRequester).onPreviewKeyEvent { event ->
                    val shortcut = isComposerSendShortcut(
                        enterPressed = event.key == Key.Enter,
                        controlPressed = event.isCtrlPressed,
                        metaPressed = event.isMetaPressed,
                    )
                    if (!shortcut) {
                        false
                    } else {
                        if (event.type == KeyEventType.KeyDown && canSend) sendDraft()
                        true
                    }
                },
                maxLines = 5,
                enabled = !snapshot.isGenerating,
            )
            AttachmentPickerButton(
                enabled = !snapshot.isGenerating && !conversationLoadFailed,
                onAttachmentPicked = { attachment ->
                    attachmentPickerError = null
                    pendingAttachments = pendingAttachments + attachment
                },
                onError = { attachmentPickerError = it },
            )
            SpeechInputButton(
                baseText = draft,
                enabled = !snapshot.isGenerating && !conversationLoadFailed,
                onTranscript = { transcript, _ ->
                    onDraftChange(chatId, transcript)
                    speechError = null
                },
                onCancelled = { speechError = null },
                onError = { speechError = it },
            )
            Button(
                enabled = canSend,
                onClick = sendDraft,
            ) { Text("发送") }
        }
    }
}

@Composable
private fun MessageCard(
    message: ChatMessage,
    latexRenderingEnabled: Boolean,
    snapshot: me.rerere.rikkahub.shared.core.chat.ChatSessionSnapshot,
    session: StreamingChatSession,
    canEdit: Boolean,
    canDelete: Boolean,
    canRegenerate: Boolean,
    onForkMessage: (ChatMessage) -> Unit,
    isFavorite: Boolean,
    onSetNodeFavorite: (Boolean) -> Unit,
) {
    if (message.isContextCheckpoint) {
        ChatMessageCheckpointDisclosure(
            message = message,
            enabled = !snapshot.isGenerating,
            onEdit = { parts -> session.editContextCheckpoint(message.id, parts) },
            onDelete = { session.deleteMessage(message.id) },
        )
        return
    }
    Surface(
        color = if (message.role == me.rerere.rikkahub.shared.core.chat.ChatRole.USER) {
            MaterialTheme.colorScheme.secondaryContainer
        } else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(message.messageRoleLabel(), style = MaterialTheme.typography.labelMedium)
            message.parts.forEach { part ->
                when (part) {
                    is ChatPart.Text -> StreamingMessageText(part.text, latexRenderingEnabled)
                    is ChatPart.Reasoning -> ChatMessageReasoningDisclosure(part.text)
                    is ChatPart.Image -> ChatImagePreview(
                        uri = part.uri,
                        contentDescription = "聊天图片附件",
                    )
                    is ChatPart.Document -> when {
                        isVideoDocumentAttachment(part.mimeType, part.fileName) ->
                            MediaAttachmentAction(part.uri, part.mimeType, isVideo = true)
                        isAudioDocumentAttachment(part.mimeType, part.fileName) ->
                            MediaAttachmentAction(part.uri, part.mimeType, isVideo = false)
                        else -> DocumentAttachmentAction(part.uri, part.fileName)
                    }
                    is ChatPart.Audio -> MediaAttachmentAction(part.uri, part.mimeType, isVideo = false)
                    is ChatPart.Video -> MediaAttachmentAction(part.uri, part.mimeType, isVideo = true)
                    is ChatPart.Tool -> FunctionToolApprovalCard(
                        tool = part,
                        isGenerating = snapshot.isGenerating,
                        isToolAvailable = part.callId !in snapshot.unavailableToolCallIds,
                        onDecision = session::resolveToolApproval,
                    )
                }
            }
            if (snapshot.wasStopped && session.canResumeApprovedToolCalls(message.id)) {
                Button(onClick = session::resumeApprovedToolCalls) {
                    Text("继续工具执行")
                }
            }
            ChatMessageInitialLoading(message, snapshot.isGenerating)
            if (message.role == me.rerere.rikkahub.shared.core.chat.ChatRole.ASSISTANT) {
                val speechText = message.parts.filterIsInstance<ChatPart.Text>().joinToString("\n") { it.text }.trim()
                if (speechText.isNotEmpty()) AssistantMessageSpeechAction(speechText)
            }
            ChatMessageCopyAction(message)
            ChatMessageShareAction(message)
            ChatMessageForkAction(
                message = message,
                enabled = canDelete && !snapshot.isGenerating,
                onFork = onForkMessage,
            )
            ChatMessageFavoriteAction(
                message = message,
                isFavorite = isFavorite,
                enabled = canDelete && !snapshot.isGenerating,
                onSetFavorite = onSetNodeFavorite,
            )
            ChatMessageDeleteAction(
                enabled = canDelete && !snapshot.isGenerating,
                onDelete = { session.deleteMessage(message.id) },
            )
            if (message.role == me.rerere.rikkahub.shared.core.chat.ChatRole.ASSISTANT) {
                ChatMessageRegenerateAction(
                    message = message,
                    enabled = !snapshot.isGenerating && canRegenerate,
                    onRegenerate = { messageId -> session.regenerateAtMessage(messageId) },
                )
            }
            if (canEdit) {
                ChatMessageEditAction(
                    message = message,
                    enabled = !snapshot.isGenerating,
                    onRegenerate = { parts -> session.editLastUserMessage(parts) },
                )
            } else if (message.role == me.rerere.rikkahub.shared.core.chat.ChatRole.USER) {
                ChatMessageEditAlternativeAction(
                    message = message,
                    enabled = !snapshot.isGenerating && canDelete,
                    onEdit = { parts -> session.editUserMessageAlternative(message.id, parts) },
                )
            }
            ChatMessageUsageSummary(message)
        }
    }
}
