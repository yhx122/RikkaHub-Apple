package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.chat.ConversationConfig

/** Changes only the provider/model selection, preserving the conversation's assistant defaults. */
fun ConversationConfig.withProviderProfile(profile: OpenAiCompatibleProfile?): ConversationConfig = copy(
    providerId = profile?.id,
    modelId = profile?.modelId,
    modelNameSnapshot = profile?.modelId,
)
