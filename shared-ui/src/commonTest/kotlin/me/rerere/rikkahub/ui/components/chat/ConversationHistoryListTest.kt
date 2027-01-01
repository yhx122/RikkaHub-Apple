package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.TimeZone
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode

class ConversationHistoryListTest {
    @Test
    fun pinActionAndCurrentStateAreBothAccessible() {
        assertEquals(ConversationPinSemantics("置顶研究", "未置顶"), conversationPinSemantics("研究", pinned = false))
        assertEquals(ConversationPinSemantics("取消研究置顶", "已置顶"), conversationPinSemantics("研究", pinned = true))
    }

    @Test
    fun filtersByTitleAndKeepsPinnedSectionAheadOfDateGroups() {
        val conversations = listOf(
            chat("old", "Old match", 1_704_067_200_000L), // 2024-01-01 UTC
            chat("pinned", "Pinned match", 1_704_153_600_000L, pinned = true), // 2024-01-02
            chat("new", "Other", 1_704_240_000_000L), // 2024-01-03
        )

        val sections = conversationHistorySections(conversations, " MATCH ", nowEpochMillis = 1_704_240_000_000L, timeZone = TimeZone.UTC)

        assertEquals(listOf("置顶", "1月1日"), sections.map { it.label })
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

        val sections = conversationHistorySections(conversations, nowEpochMillis = 1_704_240_000_000L, timeZone = TimeZone.UTC)

        assertEquals(listOf("pin-new", "pin-old"), sections[0].conversations.map { it.id })
        assertEquals(listOf("昨天", "1月1日"), sections.drop(1).map { it.label })
        assertEquals("day-new", sections[1].conversations.single().id)
    }

    @Test
    fun createTimeSortUsesCreationDatesWhileKeepingPinnedChatsFirst() {
        val jan1 = 1_704_067_200_000L
        val jan2 = 1_704_153_600_000L
        val jan3 = 1_704_240_000_000L
        val conversations = listOf(
            chat("updated", "Updated recently", jan3).copy(createdAtEpochMillis = jan1),
            chat("created", "Created recently", jan2).copy(createdAtEpochMillis = jan3),
            chat("pinned", "Pinned", jan1, pinned = true).copy(createdAtEpochMillis = jan2),
        )

        val updateSections = conversationHistorySections(
            conversations,
            nowEpochMillis = jan3,
            timeZone = TimeZone.UTC,
            sortOrder = ConversationHistorySortOrder.UPDATE_TIME,
        )
        val createSections = conversationHistorySections(
            conversations,
            nowEpochMillis = jan3,
            timeZone = TimeZone.UTC,
            sortOrder = ConversationHistorySortOrder.CREATE_TIME,
        )

        assertEquals(listOf("置顶", "今天", "1月1日"), createSections.map { it.label })
        assertEquals("pinned", createSections.first().conversations.single().id)
        assertEquals(listOf("created", "updated"), createSections.drop(1).map { it.conversations.single().id })
        assertEquals(listOf("updated", "created"), updateSections.drop(1).map { it.conversations.single().id })
    }

    @Test
    fun labelsTodayYesterdayAndCrossYearDatesInLocalTime() {
        val conversations = listOf(
            chat("today", "Today", 1_704_153_600_000L), // Jan 2 UTC
            chat("yesterday", "Yesterday", 1_704_067_200_000L), // Jan 1 UTC
            chat("older", "Older", 1_703_980_800_000L), // Dec 31 UTC
        )

        val sections = conversationHistorySections(
            conversations,
            nowEpochMillis = 1_704_153_600_000L,
            timeZone = TimeZone.UTC,
        )

        assertEquals(listOf("今天", "昨天", "2023年12月31日"), sections.map { it.label })
    }

    @Test
    fun groupsByLocalDateAcrossUtcMidnight() {
        val conversation = chat("local-today", "Local day", 1_704_151_800_000L) // Jan 1 23:30 UTC
        val sections = conversationHistorySections(
            listOf(conversation),
            nowEpochMillis = 1_704_157_200_000L, // Jan 2 01:00 UTC
            timeZone = TimeZone.of("+02:00"),
        )

        assertEquals(listOf("今天"), sections.map { it.label })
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

        assertEquals(listOf("branches"), conversationHistorySections(listOf(conversation), "BLUE ORCHARD", 20, TimeZone.UTC)
            .flatMap { it.conversations }.map { it.id })
        assertEquals(emptyList(), conversationHistorySections(listOf(conversation), "no such message", 20, TimeZone.UTC))
    }

    private fun chat(id: String, title: String, updated: Long, pinned: Boolean = false) =
        ChatConversation(id, "assistant", title, createdAtEpochMillis = updated, updatedAtEpochMillis = updated, pinned = pinned)
}
