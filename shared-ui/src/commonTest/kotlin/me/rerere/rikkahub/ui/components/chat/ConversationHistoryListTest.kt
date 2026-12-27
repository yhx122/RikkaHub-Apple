package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode
import kotlinx.datetime.TimeZone

class ConversationHistoryListTest {
    @Test
    fun filtersByTitleAndKeepsPinnedSectionAheadOfDateGroups() {
        val conversations = listOf(
            chat("old", "Old match", 1_704_067_200_000L), // 2024-01-01 UTC
            chat("pinned", "Pinned match", 1_704_153_600_000L, pinned = true), // 2024-01-02
            chat("new", "Other", 1_704_240_000_000L), // 2024-01-03
        )

        val sections = conversationHistorySections(conversations, " MATCH ", TimeZone.UTC)

        assertEquals(listOf("置顶", "2024-01-01"), sections.map { it.label })
        assertEquals(listOf("pinned"), sections[0].conversations.map { it.id })
        assertEquals(listOf("old"), sections[1].conversations.map { it.id })
    }

    @Test
    fun sortsWithinPinnedAndDateSectionsNewestFirst() {
        val conversations = listOf(
            chat("pin-old", "Pinned old", 1_704_067_200_000L, pinned = true),
            chat("pin-new", "Pinned new", 1_704_153_600_000L, pinned = true),
            chat("day-old", "Day old", 1_704_067_200_000L),
            chat("day-new", "Day new", 1_704_153_600_000L),
        )

        val sections = conversationHistorySections(conversations, timeZone = TimeZone.UTC)

        assertEquals(listOf("pin-new", "pin-old"), sections[0].conversations.map { it.id })
        assertEquals(listOf("2024-01-02", "2024-01-01"), sections.drop(1).map { it.label })
        assertEquals("day-new", sections[1].conversations.single().id)
    }

    @Test
    fun previewUsesLatestVisibleTextAndStripsMarkdown() {
        val conversation = chat("preview", "Preview", 10)
            .append(ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("Question")), createdAtEpochMillis = 1), "user", 1)
            .append(ChatMessage(role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Tool("call", "search", "{}")), createdAtEpochMillis = 2), "tool", 2)
            .append(ChatMessage(role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Text("## **Answer** [source](https://example.test)")), createdAtEpochMillis = 3), "answer", 3)

        assertEquals("Answer source", conversationHistoryPreview(conversation))
    }

    @Test
    fun previewSkipsAttachmentOnlyAndToolMessages() {
        val conversation = chat("preview", "Preview", 10)
            .append(ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("Readable prompt")), createdAtEpochMillis = 1), "user", 1)
            .append(ChatMessage(role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Image("file:///private/image.png")), createdAtEpochMillis = 2), "image", 2)
            .append(ChatMessage(role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Tool("call", "search", "{}")), createdAtEpochMillis = 3), "tool", 3)

        assertEquals("Readable prompt", conversationHistoryPreview(conversation))
    }

    @Test
    fun searchMatchesTextInUnselectedMessageAlternatives() {
        val conversation = chat("branches", "Branch history", 20).copy(
            nodes = listOf(
                MessageNode(
                    id = "node",
                    alternatives = listOf(
                        ChatMessage(
                            id = "selected",
                            role = ChatRole.ASSISTANT,
                            parts = listOf(ChatPart.Text("Current reply")),
                            createdAtEpochMillis = 1,
                        ),
                        ChatMessage(
                            id = "other-branch",
                            role = ChatRole.ASSISTANT,
                            parts = listOf(ChatPart.Text("The archived blue orchard")),
                            createdAtEpochMillis = 2,
                        ),
                    ),
                    selectedIndex = 0,
                ),
            ),
        )

        assertEquals(listOf("branches"), conversationHistorySections(listOf(conversation), "BLUE ORCHARD", TimeZone.UTC)
            .flatMap { it.conversations }.map { it.id })
        assertEquals(emptyList(), conversationHistorySections(listOf(conversation), "no such message", TimeZone.UTC))
    }

    @Test
    fun groupsByLocalDateAtTimezoneMidnightBoundary() {
        val conversation = chat("local", "Local day", 1_704_151_800_000L) // 2024-01-01 23:30 UTC

        val sections = conversationHistorySections(listOf(conversation), timeZone = TimeZone.of("+02:00"))

        assertEquals("2024-01-02", sections.single().label)
    }

    private fun chat(id: String, title: String, updated: Long, pinned: Boolean = false) =
        ChatConversation(id, "assistant", title, createdAtEpochMillis = updated, updatedAtEpochMillis = updated, pinned = pinned)
}
