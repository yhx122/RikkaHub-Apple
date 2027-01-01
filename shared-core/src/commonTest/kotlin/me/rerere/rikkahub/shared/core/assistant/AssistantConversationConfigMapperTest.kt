package me.rerere.rikkahub.shared.core.assistant

import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantConversationConfigMapperTest {
    @Test
    fun mapsAndroidAssistantDefaultsIntoNewConversationSnapshot() {
        val assistant = AssistantConfigSnapshot.decode(
            """{"assistant":{"id":"assistant-1","chatModelId":"model-ref-1","reasoningLevel":"xhigh","temperature":0.5,"topP":0.8,"maxTokens":3000,"customBodies":[{"key":"metadata","value":{"client":"rikka","source":"assistant"}},{"key":"custom_flag","value":true}],"enableWebSearch":true,"mcpServers":["mcp-a","mcp-b"],"workspaceId":"workspace-a","enabledSkills":["review","search"],"modeInjectionIds":["mode-a"],"lorebookIds":["lore-a","lore-b"]}}""",
        )

        assertEquals(
            ConversationConfig(
                assistantChatModelId = "model-ref-1",
                temperature = 0.5,
                topP = 0.8,
                maxTokens = 3000,
                customBody = kotlinx.serialization.json.buildJsonObject {
                    put("metadata", kotlinx.serialization.json.buildJsonObject {
                        put("client", "rikka")
                        put("source", "assistant")
                    })
                    put("custom_flag", true)
                },
                reasoningLevel = ReasoningLevel.XHIGH,
                webSearchEnabled = true,
                builtInSearchEnabled = true,
                mcpServerIds = setOf("mcp-a", "mcp-b"),
                workspaceId = "workspace-a",
                enabledSkills = setOf("review", "search"),
                modeInjectionIds = setOf("mode-a"),
                lorebookIds = setOf("lore-a", "lore-b"),
            ),
            assistant.initialConversationConfig(builtInSearchEnabled = true),
        )
    }

    @Test
    fun preservesExistingConversationSnapshotAndMapsLegacyReasoningDisabled() {
        val assistant = AssistantConfigSnapshot.decode(
            """{"assistant":{"reasoningEnabled":false,"enableWebSearch":true,"mcpServers":["new-server"]}}""",
        )
        val existing = ConversationConfig(
            modelId = "fixed-provider-model",
            reasoningLevel = ReasoningLevel.MEDIUM,
            webSearchEnabled = false,
            mcpServerIds = setOf("old-server"),
            workspaceId = "old-workspace",
        )

        assertEquals(existing, assistant.initialConversationConfig(existing, builtInSearchEnabled = true))
        assertEquals(ReasoningLevel.OFF, assistant.initialConversationConfig().reasoningLevel)
    }
}
