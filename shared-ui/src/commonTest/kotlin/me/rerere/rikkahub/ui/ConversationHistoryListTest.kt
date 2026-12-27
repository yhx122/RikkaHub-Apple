package me.rerere.rikkahub.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rerere.rikkahub.shared.core.chat.ChatConversation

class ConversationHistoryListTest {
    @Test
    fun filtersByTitleAndKeepsPinnedSectionAheadOfDateGroups() {
        val conversations = listOf(
            chat("old", "Old match", 1_704_067_200_000L), // 2024-01-01 UTC
            chat("pinned", "Pinned match", 1_704_153_600_000L, pinned = true), // 2024-01-02
            chat("new", "Other", 1_704_240_000_000L), // 2024-01-03
        )

        val sections = conversationHistorySections(conversations, " MATCH ")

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

        val sections = conversationHistorySections(conversations)

        assertEquals(listOf("pin-new", "pin-old"), sections[0].conversations.map { it.id })
        assertEquals(listOf("2024-01-02", "2024-01-01"), sections.drop(1).map { it.label })
        assertEquals("day-new", sections[1].conversations.single().id)
    }

    private fun chat(id: String, title: String, updated: Long, pinned: Boolean = false) =
        ChatConversation(id, "assistant", title, createdAtEpochMillis = updated, updatedAtEpochMillis = updated, pinned = pinned)
}
