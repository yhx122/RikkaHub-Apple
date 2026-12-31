package me.rerere.rikkahub.shared.core.provider

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.skills.IndexedSkill
import me.rerere.rikkahub.shared.core.skills.SkillFrontmatter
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
    fun addsAgentInstructionAndSkillCatalogButLeavesNormalModeUntouched() {
        val conversation = ChatConversation(
            "conversation", "assistant", createdAtEpochMillis = 42,
            config = ConversationConfig(agentModeEnabled = true),
        )
        val system = ChatMessage(
            role = ChatRole.SYSTEM,
            parts = listOf(ChatPart.Text("assistant prompt")),
            createdAtEpochMillis = 42,
        )
        val user = ChatMessage(
            role = ChatRole.USER,
            parts = listOf(ChatPart.Text("research")),
            createdAtEpochMillis = 43,
        )

        val skill = IndexedSkill(
            SkillFrontmatter("research", "Research carefully"),
            "Use primary sources and report uncertainty.",
            enabled = true,
        )
        val agentMessages = addAgentModeInstruction(conversation, listOf(system, user), listOf(skill))
        assertEquals(2, agentMessages.size)
        assertEquals(ChatRole.SYSTEM, agentMessages.first().role)
        assertEquals("assistant prompt", (agentMessages.first().parts.first() as ChatPart.Text).text)
        val instruction = agentMessages.first().parts.drop(1).filterIsInstance<ChatPart.Text>().single().text
        assertTrue(instruction.contains("Agent mode"))
        assertTrue(instruction.contains("<name>research</name>"))
        assertTrue(instruction.contains("use_skill"))
        assertFalse(instruction.contains("Use primary sources"))
        assertEquals(user, agentMessages.last())
        val normalMessages = addAgentModeInstruction(
            conversation.copy(config = ConversationConfig()),
            listOf(system, user),
            listOf(skill),
        )
        assertEquals(listOf(system, user), normalMessages)
        assertFalse(normalMessages.any { message ->
            message.parts.filterIsInstance<ChatPart.Text>().any { it.text.contains("Use primary sources") }
        })
    }

    @Test
    fun enabledSkillContextHasStrictTotalSizeLimit() {
        val skill = IndexedSkill(
            SkillFrontmatter("long", "Long instructions"),
            "x".repeat(20_000),
            enabled = true,
        )
        assertTrue(buildAgentSkillContext(List(4) { skill }).length <= 24_000)
    }
}
