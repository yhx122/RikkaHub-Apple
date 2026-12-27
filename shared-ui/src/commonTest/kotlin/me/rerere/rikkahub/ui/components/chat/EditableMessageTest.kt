package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole

class EditableMessageTest {
    @Test
    fun returnsFinalUserIdForCompletedQuestionAndAnswer() {
        val conversation = ChatConversation("normal", "assistant", createdAtEpochMillis = 1)
            .append(message("u1", ChatRole.USER), "user-node", 1)
            .append(message("a1", ChatRole.ASSISTANT), "answer-node", 2)

        assertEquals("u1", latestEditableUserMessageId(conversation))
    }

    @Test
    fun doesNotOfferEditAfterToolRound() {
        val conversation = ChatConversation("tool", "assistant", createdAtEpochMillis = 1)
            .append(message("u1", ChatRole.USER), "user-node", 1)
            .append(message("a1", ChatRole.ASSISTANT), "call-node", 2)
            .append(message("t1", ChatRole.TOOL), "tool-node", 3)
            .append(message("a2", ChatRole.ASSISTANT), "followup-node", 4)

        assertNull(latestEditableUserMessageId(conversation))
    }

    @Test
    fun rejectsUserOnlyAndEmptyConversation() {
        val userOnly = ChatConversation("user-only", "assistant", createdAtEpochMillis = 1)
            .append(message("u1", ChatRole.USER), "user-node", 1)
        val empty = ChatConversation("empty", "assistant", createdAtEpochMillis = 1)

        assertNull(latestEditableUserMessageId(userOnly))
        assertNull(latestEditableUserMessageId(empty))
    }

    private fun message(id: String, role: ChatRole) =
        ChatMessage(id, role, listOf(ChatPart.Text(id)), createdAtEpochMillis = 1)
}
