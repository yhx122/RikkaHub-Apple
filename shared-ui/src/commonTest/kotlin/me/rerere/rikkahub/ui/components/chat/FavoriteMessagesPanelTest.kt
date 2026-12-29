package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode

class FavoriteMessagesPanelTest {
    @Test
    fun projectsOnlyFavoriteNodesWithSelectedMessageAndStableTarget() {
        val conversations = listOf(
            ChatConversation(
                id = "older-chat",
                assistantId = "assistant",
                title = "Notes",
                createdAtEpochMillis = 1,
                nodes = listOf(
                    MessageNode(
                        id = "saved-node",
                        alternatives = listOf(
                            message("old-alternative", "old branch", 20),
                            message("selected-alternative", "saved answer", 30, ChatRole.ASSISTANT),
                        ),
                        selectedIndex = 1,
                        isFavorite = true,
                    ),
                    MessageNode("not-saved", listOf(message("other", "skip", 90))),
                ),
            ),
            ChatConversation(
                id = "new-chat",
                assistantId = "assistant",
                title = "Recent",
                createdAtEpochMillis = 2,
                nodes = listOf(
                    MessageNode("new-favorite", listOf(message("new-message", "new text", 40)), isFavorite = true),
                ),
            ),
        )

        val result = favoriteMessages(conversations)

        assertEquals(listOf("new-chat" to "new-favorite", "older-chat" to "saved-node"), result.map { it.conversationId to it.nodeId })
        assertEquals("saved answer", result.last().preview)
        assertEquals("助手消息", result.last().roleLabel)
        assertEquals(30, result.last().createdAtEpochMillis)
    }

    @Test
    fun multimediaFavoriteHasReadablePreviewWhenItContainsNoText() {
        val conversation = ChatConversation(
            id = "chat",
            assistantId = "assistant",
            createdAtEpochMillis = 0,
            nodes = listOf(
                MessageNode("image-node", listOf(ChatMessage(
                    id = "image-message",
                    role = ChatRole.USER,
                    parts = listOf(ChatPart.Image("file://image.png")),
                    createdAtEpochMillis = 1,
                )), isFavorite = true),
            ),
        )

        assertEquals("图片消息", favoriteMessages(listOf(conversation)).single().preview)
    }

    @Test
    fun favoriteCardAndRemoveActionLabelsIdentifyConversationRoleAndPreview() {
        val item = FavoriteMessageListItem(
            conversationId = "chat",
            nodeId = "node",
            conversationTitle = "项目讨论",
            preview = "检查发布构建",
            roleLabel = "用户消息",
            createdAtEpochMillis = 1,
        )

        assertEquals("会话：项目讨论；用户消息；消息：检查发布构建", favoriteMessageCardAccessibilityLabel(item))
        assertEquals("取消收藏：项目讨论中的用户消息", removeFavoriteActionAccessibilityLabel(item))
        assertEquals("已取消收藏：项目讨论中的用户消息", favoriteRemovedSnackbarMessage(item))
        assertEquals("撤销", FAVORITE_UNDO_ACTION_LABEL)
    }

    private fun message(id: String, text: String, time: Long, role: ChatRole = ChatRole.USER) =
        ChatMessage(id = id, role = role, parts = listOf(ChatPart.Text(text)), createdAtEpochMillis = time)
}
