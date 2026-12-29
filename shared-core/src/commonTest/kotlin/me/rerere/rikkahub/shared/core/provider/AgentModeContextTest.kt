package me.rerere.rikkahub.shared.core.provider

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentModeContextTest {
    @Test
    fun agentModeSettingRoundTripsAndOlderSnapshotsDefaultToDisabled() {
        val enabled = ConversationConfig(agentModeEnabled = true, webSearchEnabled = true)
        assertEquals(enabled, Json.decodeFromString<ConversationConfig>(Json.encodeToString(enabled)))
        assertFalse(Json.decodeFromString<ConversationConfig>("{\"webSearchEnabled\":true}").agentModeEnabled)
    }

    @Test
    fun addsAgentInstructionToProviderContextButLeavesNormalModeUntouched() {
        val conversation = ChatConversation(
            "conversation", "assistant", createdAtEpochMillis = 42,
            config = ConversationConfig(agentModeEnabled = true),
        )
        val system = ChatMessage(role = ChatRole.SYSTEM, parts = listOf(ChatPart.Text("assistant prompt")), createdAtEpochMillis = 42)
        val user = ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("research")), createdAtEpochMillis = 43)

        val agentMessages = addAgentModeInstruction(conversation, listOf(system, user))
        assertEquals(2, agentMessages.size)
        assertEquals(ChatRole.SYSTEM, agentMessages.first().role)
        assertEquals("assistant prompt", (agentMessages.first().parts.first() as ChatPart.Text).text)
        assertTrue(agentMessages.first().parts.drop(1).filterIsInstance<ChatPart.Text>().single().text.contains("Agent mode"))
        assertEquals(user, agentMessages.last())
        assertEquals(listOf(system, user), addAgentModeInstruction(conversation.copy(config = ConversationConfig()), listOf(system, user)))
    }
}
