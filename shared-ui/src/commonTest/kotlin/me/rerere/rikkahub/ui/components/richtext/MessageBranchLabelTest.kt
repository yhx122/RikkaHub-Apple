package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode
import kotlin.test.Test
import kotlin.test.assertEquals

class MessageBranchLabelTest {
    @Test
    fun reportsOneBasedSelectedAlternativeAndExactTotal() {
        val node = MessageNode(
            id = "assistant-node",
            alternatives = listOf(message("a"), message("b"), message("c")),
            selectedIndex = 1,
        )

        assertEquals("2/3", node.branchPositionLabel())
    }

    private fun message(id: String) = ChatMessage(
        id = id,
        role = ChatRole.ASSISTANT,
        parts = emptyList(),
        createdAtEpochMillis = 1,
    )
}
