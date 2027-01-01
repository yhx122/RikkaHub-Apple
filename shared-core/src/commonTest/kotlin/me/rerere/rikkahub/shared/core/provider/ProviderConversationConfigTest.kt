package me.rerere.rikkahub.shared.core.provider

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderConversationConfigTest {
    @Test
    fun changingProviderKeepsAssistantAndConversationDefaults() {
        val initial = ConversationConfig(
            providerId = "old-provider",
            modelId = "old-model",
            modelNameSnapshot = "Old display name",
            assistantChatModelId = "android-model-reference",
            temperature = 0.3,
            topP = 0.8,
            maxTokens = 1_200,
            customBody = JsonObject(mapOf("thinking" to JsonPrimitive(true))),
            reasoningLevel = ReasoningLevel.HIGH,
            agentModeEnabled = true,
            webSearchEnabled = true,
            mcpServerIds = setOf("mcp-one"),
            enabledSkills = setOf("skill-one"),
        )
        val selected = OpenAiCompatibleProfile(
            id = "new-provider",
            name = "New provider",
            baseUrl = "https://example.test/v1",
            modelId = "new-model",
        )

        val updated = initial.withProviderProfile(selected)

        assertEquals("new-provider", updated.providerId)
        assertEquals("new-model", updated.modelId)
        assertEquals("new-model", updated.modelNameSnapshot)
        assertEquals("android-model-reference", updated.assistantChatModelId)
        assertEquals(0.3, updated.temperature)
        assertEquals(0.8, updated.topP)
        assertEquals(1_200, updated.maxTokens)
        assertEquals(initial.customBody, updated.customBody)
        assertEquals(ReasoningLevel.HIGH, updated.reasoningLevel)
        assertEquals(true, updated.agentModeEnabled)
        assertEquals(true, updated.webSearchEnabled)
        assertEquals(setOf("mcp-one"), updated.mcpServerIds)
        assertEquals(setOf("skill-one"), updated.enabledSkills)
    }

    @Test
    fun clearingProviderKeepsAssistantDefaultsAndClearsOnlyProviderSelection() {
        val initial = ConversationConfig(
            providerId = "old-provider",
            modelId = "old-model",
            modelNameSnapshot = "Old model",
            assistantChatModelId = "android-model-reference",
            temperature = 0.3,
            webSearchEnabled = true,
        )

        val updated = initial.withProviderProfile(null)

        assertEquals(null, updated.providerId)
        assertEquals(null, updated.modelId)
        assertEquals(null, updated.modelNameSnapshot)
        assertEquals("android-model-reference", updated.assistantChatModelId)
        assertEquals(0.3, updated.temperature)
        assertEquals(true, updated.webSearchEnabled)
    }
}
