package me.rerere.rikkahub.shared.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationSessionTransitionTest {
    @Test
    fun mergesOutgoingMessagesBeforeSwitchAndKeepsEachConversationDraftSeparate() {
        val outgoing = ChatConversation(
            id = "old",
            assistantId = "assistant",
            draftText = "draft for old",
            createdAtEpochMillis = 1,
        )
        val imported = ChatConversation(
            id = "imported",
            assistantId = "assistant",
            draftText = "draft for imported",
            createdAtEpochMillis = 2,
        )
        val selectedLibrary = ConversationLibrary(listOf(outgoing, imported), "imported")
        val liveSnapshot = outgoing.copy(
            draftText = "stale session draft",
            nodes = listOf(
                MessageNode("node", listOf(ChatMessage("message", ChatRole.ASSISTANT, listOf(ChatPart.Text("latest answer")), 3))),
            ),
            updatedAtEpochMillis = 3,
        )

        val transitioned = selectedLibrary.mergeOutgoingSessionBeforeSwitch("old", liveSnapshot)

        assertEquals("imported", transitioned.activeId)
        assertEquals("draft for old", transitioned.conversations.first().draftText)
        assertEquals("draft for imported", transitioned.active.draftText)
        assertEquals("latest answer", transitioned.conversations.first().selectedMessages.single().textContent())
    }

    @Test
    fun doesNotOverwriteLibraryWhenTheOutgoingSessionNoLongerMatches() {
        val library = ConversationLibrary(
            listOf(ChatConversation("old", "assistant", createdAtEpochMillis = 1)),
            "old",
        ).create(ChatConversation("new", "assistant", createdAtEpochMillis = 2))

        assertEquals(library, library.mergeOutgoingSessionBeforeSwitch("old", ChatConversation("other", "assistant", createdAtEpochMillis = 3)))
    }
}
