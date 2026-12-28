package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthAccessTokenResolver
import me.rerere.rikkahub.shared.core.search.SearchFunctionTools

/** Resolve the conversation's provider before looking up any credentials. */
class ProfileChatTransport(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val imageResolver: LocalImageResolver? = null,
    private val documentResolver: LocalDocumentResolver? = null,
    private val toolDefinitions: (ChatConversation, List<ChatMessage>) -> List<OpenAiToolDefinition> = { _, _ -> emptyList() },
    private val catalog: () -> ProviderProfileCatalog,
) : ChatStreamTransport {
    private val oauthTokens = OAuthAccessTokenResolver(client, vault)

    private val openAi = OpenAiCompatibleStreamingProvider(
        client,
        imageResolver = imageResolver,
        documentResolver = documentResolver,
    )

    override fun stream(conversation: ChatConversation, messages: List<ChatMessage>): Flow<ChatStreamEvent> = flow {
        val profiles = catalog()
        val id = conversation.config?.providerId ?: profiles.activeProfileId
        val profile = profiles.profiles.singleOrNull { it.id == id }
            ?: error("Conversation provider is unavailable")
        val tools = filterAssistantToolDefinitions(conversation, toolDefinitions(conversation, messages))
        val oauthToken = if (profile.oauth != null && profile.protocol != ProviderProtocol.GEMINI) {
            oauthTokens.resolve(profile.id, profile.oauth)
        } else null
        val apiKey = vault.getSecret(profile.id, OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL)?.takeIf(String::isNotBlank)
        fun streamWithToken(token: String?): Flow<ChatStreamEvent> = when (profile.protocol) {
            ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI -> NativeChatTransport(
                client,
                vault,
                profile,
                tools = tools,
                reasoningLevel = conversation.config?.effectiveReasoningLevel ?: ReasoningLevel.AUTO,
                builtInSearchEnabled = conversation.config?.builtInSearchEnabled == true,
                temperature = conversation.config?.temperature,
                topP = conversation.config?.topP,
                maxTokens = conversation.config?.maxTokens,
                oauthAccessToken = token,
                imageResolver = imageResolver,
                documentResolver = documentResolver,
                customBody = mergeCustomRequestBody(conversation.config?.customBody ?: kotlinx.serialization.json.JsonObject(emptyMap()), profile.customBody),
            ).stream(conversation, messages)
            ProviderProtocol.OPENAI -> openAi.stream(
                OpenAiCompatibleRequest(
                    baseUrl = profile.baseUrl,
                    apiKey = token ?: apiKey,
                    model = profile.modelId,
                    messages = messages,
                    temperature = conversation.config?.temperature,
                    topP = conversation.config?.topP,
                    maxTokens = conversation.config?.maxTokens,
                    reasoningLevel = conversation.config?.effectiveReasoningLevel ?: ReasoningLevel.AUTO,
                    includeUsage = true,
                    tools = tools,
                    headers = profile.customHeaderNames.mapNotNull { name ->
                        vault.getSecret(profile.id, "header:$name")?.let { name to it }
                    }.toMap(),
                    customBody = mergeCustomRequestBody(conversation.config?.customBody ?: kotlinx.serialization.json.JsonObject(emptyMap()), profile.customBody),
                ),
            )
        }
        try {
            emitAll(streamWithToken(oauthToken))
        } catch (failure: ProviderHttpException) {
            val oauth = profile.oauth
            if (failure.statusCode != 401 || oauth == null || oauthToken == null) throw failure
            val refreshed = oauthTokens.resolve(profile.id, oauth, rejectedAccessToken = oauthToken)
                ?.takeIf { it != oauthToken } ?: throw failure
            emitAll(streamWithToken(refreshed))
        }
    }
}

/** Android exposes search_web/scrape_web only when the selected assistant enables web search. */
internal fun filterAssistantToolDefinitions(
    conversation: ChatConversation,
    definitions: List<OpenAiToolDefinition>,
): List<OpenAiToolDefinition> = if (conversation.config?.webSearchEnabled == true) {
    definitions
} else {
    definitions.filterNot { it.name == SearchFunctionTools.SEARCH_WEB || it.name == SearchFunctionTools.SCRAPE_WEB }
}
