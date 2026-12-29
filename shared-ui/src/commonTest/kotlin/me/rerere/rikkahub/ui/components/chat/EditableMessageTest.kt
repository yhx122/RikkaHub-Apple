package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole

class EditableMessageTest {
    @Test
    fun forkActionSupportsUserAndAssistantMessagesOnly() {
        assertTrue(supportsMessageFork(message("u", ChatRole.USER)))
        assertTrue(supportsMessageFork(message("a", ChatRole.ASSISTANT)))
        assertFalse(supportsMessageFork(message("s", ChatRole.SYSTEM)))
        assertFalse(supportsMessageFork(message("t", ChatRole.TOOL)))
    }

    @Test
    fun forkActionModelAnnouncesDestinationAndAvailability() {
        assertEquals(
            MessageForkActionModel("从此处分叉", "从此消息创建新会话", "可用"),
            messageForkActionModel(enabled = true),
        )
        assertEquals(
            MessageForkActionModel("从此处分叉", "从此消息创建新会话", "当前不可用"),
            messageForkActionModel(enabled = false),
        )
    }

    @Test
    fun favoriteActionSupportsUserAndAssistantMessagesOnly() {
        assertTrue(supportsMessageFavorite(message("u", ChatRole.USER)))
        assertTrue(supportsMessageFavorite(message("a", ChatRole.ASSISTANT)))
        assertFalse(supportsMessageFavorite(message("s", ChatRole.SYSTEM)))
        assertFalse(supportsMessageFavorite(message("t", ChatRole.TOOL)))
    }

    @Test
    fun favoriteActionModelAnnouncesCurrentStateAndNextAction() {
        assertEquals(MessageFavoriteActionModel("收藏", "收藏消息", "消息未收藏"), messageFavoriteActionModel(false))
        assertEquals(MessageFavoriteActionModel("取消收藏", "取消收藏消息", "消息已收藏"), messageFavoriteActionModel(true))
    }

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

    @Test
    fun editingMultimodalUserMessageRetainsAttachmentsAndTheirOrder() {
        val image = ChatPart.Image("file://image")
        val document = ChatPart.Document("file://doc", "notes.md", "text/markdown")
        val message = ChatMessage(
            "u-media",
            ChatRole.USER,
            listOf(ChatPart.Text("old prompt"), image, document),
            createdAtEpochMillis = 1,
        )

        assertEquals(
            listOf(ChatPart.Text("updated prompt"), image, document),
            editedUserMessageParts(message, "updated prompt"),
        )
    }

    @Test
    fun attachmentOnlyUserMessageCanBeEditedWithoutDroppingAttachments() {
        val image = ChatPart.Image("file://image")
        val message = ChatMessage("u-image", ChatRole.USER, listOf(image), createdAtEpochMillis = 1)

        assertEquals(listOf(image), editedUserMessageParts(message, ""))
        assertNull(
            editedUserMessageParts(
                ChatMessage("assistant", ChatRole.ASSISTANT, listOf(ChatPart.Text("response")), createdAtEpochMillis = 2),
                "new text",
            ),
        )
    }

    private fun message(id: String, role: ChatRole) =
        ChatMessage(id, role, listOf(ChatPart.Text(id)), createdAtEpochMillis = 1)
}
