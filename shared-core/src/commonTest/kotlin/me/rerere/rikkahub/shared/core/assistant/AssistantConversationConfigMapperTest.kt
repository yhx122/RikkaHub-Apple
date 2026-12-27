package me.rerere.rikkahub.shared.core.assistant

import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantConversationConfigMapperTest {
    @Test
    fun mapsAndroidAssistantDefaultsIntoNewConversationSnapshot() {
        val assistant = AssistantConfigSnapshot.decode(
            """{"assistant":{"id":"assistant-1","chatModelId":"model-ref-1","reasoningLevel":"xhigh","temperature":0.5,"topP":0.8,"maxTokens":3000,"enableWebSearch":true,"mcpServers":["mcp-a","mcp-b"],"workspaceId":"workspace-a","enabledSkills":["review","search"]}}""",
        )

        assertEquals(
            ConversationConfig(
                assistantChatModelId = "model-ref-1",
                temperature = 0.5,
                topP = 0.8,
                maxTokens = 3000,
                reasoningLevel = ReasoningLevel.XHIGH,
                webSearchEnabled = true,
                builtInSearchEnabled = true,
                mcpServerIds = setOf("mcp-a", "mcp-b"),
                workspaceId = "workspace-a",
                enabledSkills = setOf("review", "search"),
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
