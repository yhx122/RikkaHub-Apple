package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantModelProfileSelectionTest {
    private val importedProfile = OpenAiCompatibleProfile(
        id = "android-provider:android-model-id",
        name = "Imported Gemini",
        baseUrl = "https://generativelanguage.googleapis.com",
        modelId = "gemini-2.5-pro",
        protocol = ProviderProtocol.GEMINI,
    )
    private val globalProfile = OpenAiCompatibleProfile(
        id = "active-openai",
        name = "Default OpenAI",
        baseUrl = "https://api.openai.com/v1",
        modelId = "gpt-4o-mini",
    )

    @Test
    fun androidStableAssistantModelIdSelectsItsImportedProviderProfile() {
        val catalog = ProviderProfileCatalog(listOf(globalProfile, importedProfile), globalProfile.id)

        val selected = catalog.resolveAssistantModelProfile("android-model-id", globalProfile.id)

        assertEquals(importedProfile, selected)
    }

    @Test
    fun uniqueModelIdCanSelectProfileWhenAssistantStoresModelString() {
        val catalog = ProviderProfileCatalog(listOf(globalProfile, importedProfile), globalProfile.id)

        assertEquals(importedProfile, catalog.profileForAssistantModelId("gemini-2.5-pro"))
    }

    @Test
    fun unresolvedOrAmbiguousAssistantModelKeepsSelectedProvider() {
        val duplicate = importedProfile.copy(id = "another-provider:other-model-id")
        val catalog = ProviderProfileCatalog(listOf(globalProfile, importedProfile, duplicate), globalProfile.id)

        assertEquals(globalProfile, catalog.resolveAssistantModelProfile("missing-model", globalProfile.id))
        assertEquals(globalProfile, catalog.resolveAssistantModelProfile("gemini-2.5-pro", globalProfile.id))
    }

    @Test
    fun initialAssistantConversationRoutesToItsModelProfileAndKeepsAssistantDefaults() {
        val catalog = ProviderProfileCatalog(listOf(globalProfile, importedProfile), globalProfile.id)
        val assistant = AssistantConfigSnapshot.decode(
            """{"assistant":{"id":"assistant","name":"Gemini assistant","chatModelId":"android-model-id","temperature":0.25,"maxTokens":900,"enableWebSearch":true},"conversationConfig":{}}""",
        )
        val fallback = ConversationConfig(
            providerId = globalProfile.id,
            modelId = globalProfile.modelId,
            modelNameSnapshot = globalProfile.modelId,
            builtInSearchEnabled = true,
        )

        val config = assistant.initialConversationConfigForProviders(
            catalog = catalog,
            fallback = fallback,
            fallbackProfileId = globalProfile.id,
            builtInSearchEnabled = true,
        )

        assertEquals(importedProfile.id, config.providerId)
        assertEquals(importedProfile.modelId, config.modelId)
        assertEquals(importedProfile.modelId, config.modelNameSnapshot)
        assertEquals("android-model-id", config.assistantChatModelId)
        assertEquals(0.25, config.temperature)
        assertEquals(900, config.maxTokens)
        assertEquals(true, config.webSearchEnabled)
        assertEquals(true, config.builtInSearchEnabled)
    }
}
