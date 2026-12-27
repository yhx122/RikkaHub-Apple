package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore

/** Resolve the conversation's provider before looking up any credentials. */
class ProfileChatTransport(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val imageResolver: LocalImageResolver? = null,
    private val documentResolver: LocalDocumentResolver? = null,
    private val toolDefinitions: (ChatConversation, List<ChatMessage>) -> List<OpenAiToolDefinition> = { _, _ -> emptyList() },
    private val catalog: () -> ProviderProfileCatalog,
) : ChatStreamTransport {
    private val openAi = OpenAiCompatibleStreamingProvider(
        client,
        imageResolver = imageResolver,
        documentResolver = documentResolver,
    )

    override fun stream(conversation: ChatConversation, messages: List<ChatMessage>): Flow<ChatStreamEvent> {
        val profiles = catalog()
        val id = conversation.config?.providerId ?: profiles.activeProfileId
        val profile = profiles.profiles.singleOrNull { it.id == id }
            ?: error("Conversation provider is unavailable")
        val tools = toolDefinitions(conversation, messages)
        val oauthToken = if (profile.oauth != null) vault.getSecret(profile.id, OAuthCredentialVaultStore.ACCESS_TOKEN)?.takeIf(String::isNotBlank) else null
        val apiKey = vault.getSecret(profile.id, OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL)?.takeIf(String::isNotBlank)
        return when (profile.protocol) {
            ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI ->
                NativeChatTransport(
                    client,
                    vault,
                    profile,
                    tools = tools,
                    reasoningLevel = conversation.config?.effectiveReasoningLevel ?: ReasoningLevel.AUTO,
                    builtInSearchEnabled = conversation.config?.builtInSearchEnabled == true,
                    temperature = conversation.config?.temperature,
                    topP = conversation.config?.topP,
                    maxTokens = conversation.config?.maxTokens,
                    oauthAccessToken = oauthToken,
                    imageResolver = imageResolver,
                    documentResolver = documentResolver,
                ).stream(conversation, messages)
            ProviderProtocol.OPENAI -> openAi.stream(
                OpenAiCompatibleRequest(
                    baseUrl = profile.baseUrl,
                    apiKey = oauthToken ?: apiKey,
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
                ),
            )
        }
    }
}
