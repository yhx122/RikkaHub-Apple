package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthAccessTokenResolver
import me.rerere.rikkahub.shared.core.search.SearchFunctionTools
import me.rerere.rikkahub.shared.core.skills.IndexedSkill

private const val AGENT_MODE_INSTRUCTION =
    "You are operating in Agent mode. Work through the user's task in deliberate steps. " +
        "Use available tools when useful, inspect their results, and continue with further steps when needed. " +
        "Respect tool approval requests and do not claim an action succeeded unless its result confirms it. " +
        "Give a concise final response when the task is complete."
private const val MAX_AGENT_SKILL_CONTEXT_CHARS = 24_000
private const val MAX_AGENT_SKILL_CHARS = 12_000

/** Resolve the conversation's provider before looking up any credentials. */
class ProfileChatTransport(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val imageResolver: LocalImageResolver? = null,
    private val documentResolver: LocalDocumentResolver? = null,
    private val toolDefinitions: (ChatConversation, List<ChatMessage>) -> List<OpenAiToolDefinition> = { _, _ -> emptyList() },
    private val loadAgentSkills: suspend (Set<String>?) -> List<IndexedSkill> = { emptyList() },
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
        val agentSkills = if (conversation.config?.agentModeEnabled == true) {
            loadAgentSkills(conversation.config?.enabledSkills?.takeIf { it.isNotEmpty() })
        } else emptyList()
        val requestMessages = addAgentModeInstruction(conversation, messages, agentSkills)
        val tools = filterAssistantToolDefinitions(conversation, toolDefinitions(conversation, requestMessages))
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
            ).stream(conversation, requestMessages)
            ProviderProtocol.OPENAI -> openAi.stream(
                OpenAiCompatibleRequest(
                    baseUrl = profile.baseUrl,
                    apiKey = token ?: apiKey,
                    model = profile.modelId,
                    messages = requestMessages,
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

/** Adds an explicit task-oriented system instruction without changing persisted chat history. */
internal fun addAgentModeInstruction(
    conversation: ChatConversation,
    messages: List<ChatMessage>,
    skills: List<IndexedSkill> = emptyList(),
): List<ChatMessage> {
    if (conversation.config?.agentModeEnabled != true) return messages
    val context = buildAgentSkillContext(skills)
    val agentInstruction = buildString {
        append(AGENT_MODE_INSTRUCTION)
        if (context.isNotEmpty()) {
            append("\n\nEnabled skill instructions follow. Apply only the skills relevant to the task.\n")
            append(context)
        }
    }
    val firstSystemIndex = messages.indexOfFirst { it.role == ChatRole.SYSTEM }
    if (firstSystemIndex >= 0) return messages.toMutableList().also { updated ->
        val system = updated[firstSystemIndex]
        updated[firstSystemIndex] = system.copy(parts = system.parts + ChatPart.Text(agentInstruction))
    }
    val instruction = ChatMessage(
        role = ChatRole.SYSTEM,
        parts = listOf(ChatPart.Text(agentInstruction)),
        createdAtEpochMillis = messages.firstOrNull()?.createdAtEpochMillis ?: conversation.createdAtEpochMillis,
    )
    return listOf(instruction) + messages
}

internal fun buildAgentSkillContext(skills: List<IndexedSkill>): String = buildString {
    var remaining = MAX_AGENT_SKILL_CONTEXT_CHARS
    for (skill in skills) {
        if (remaining <= 0) break
        if (skill.content.isBlank()) continue
        val safeName = skill.metadata.name.take(128)
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val safeDescription = skill.metadata.description.take(512)
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val opening = "<skill name=\"$safeName\" description=\"$safeDescription\">\n"
        val closing = "\n</skill>\n"
        val contentBudget = (remaining - opening.length - closing.length).coerceAtLeast(0)
        if (contentBudget == 0) break
        val content = skill.content.take(minOf(MAX_AGENT_SKILL_CHARS, contentBudget))
        val section = opening + content + closing
        append(section)
        remaining -= section.length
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
