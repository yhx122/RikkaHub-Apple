package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.initialConversationConfig
import me.rerere.rikkahub.shared.core.chat.ConversationConfig

/** Finds the Apple profile imported for an Android assistant's stable model ID. */
fun ProviderProfileCatalog.profileForAssistantModelId(modelId: String?): OpenAiCompatibleProfile? {
    val wanted = modelId?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val stableIdMatches = profiles.filter { profile ->
        profile.id == wanted || profile.id.endsWith(":$wanted")
    }
    if (stableIdMatches.size == 1) return stableIdMatches.single()
    if (stableIdMatches.size > 1) return null

    return profiles.filter { it.modelId == wanted }.singleOrNull()
}

/** Applies an assistant-specific model when resolvable, otherwise keeps the chosen Provider. */
fun ProviderProfileCatalog.resolveAssistantModelProfile(
    assistantModelId: String?,
    fallbackProfileId: String?,
): OpenAiCompatibleProfile? = profileForAssistantModelId(assistantModelId)
    ?: profiles.firstOrNull { it.id == fallbackProfileId }

/** Captures Android assistant defaults and binds its selected model to the matching Provider. */
fun AssistantConfigSnapshot.initialConversationConfigForProviders(
    catalog: ProviderProfileCatalog,
    fallback: ConversationConfig?,
    fallbackProfileId: String? = fallback?.providerId,
    builtInSearchEnabled: Boolean = false,
): ConversationConfig {
    val assistantConfig = initialConversationConfig(builtInSearchEnabled = builtInSearchEnabled)
    val profile = catalog.resolveAssistantModelProfile(assistantConfig.assistantChatModelId, fallbackProfileId)
    return assistantConfig.copy(
        providerId = profile?.id ?: fallback?.providerId,
        modelId = profile?.modelId ?: fallback?.modelId,
        modelNameSnapshot = profile?.modelId ?: fallback?.modelNameSnapshot,
    )
}
