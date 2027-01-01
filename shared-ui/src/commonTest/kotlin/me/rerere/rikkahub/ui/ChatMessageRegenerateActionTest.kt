package me.rerere.rikkahub.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole

class ChatMessageRegenerateActionTest {
    @Test
    fun regenerateActionForwardsOnlyAValidAssistantMessageId() {
        val assistant = ChatMessage("assistant-branch", ChatRole.ASSISTANT, listOf(ChatPart.Text("answer")), 1)
        val user = ChatMessage("user-message", ChatRole.USER, listOf(ChatPart.Text("question")), 1)
        val invalidAssistant = ChatMessage("", ChatRole.ASSISTANT, listOf(ChatPart.Text("answer")), 1)

        assertEquals("assistant-branch", regenerationTargetMessageId(assistant))
        assertNull(regenerationTargetMessageId(user))
        assertNull(regenerationTargetMessageId(invalidAssistant))
    }
}
