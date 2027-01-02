package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode

class ConversationMessageSearchTest {
    @Test
    fun searchesAllConversationsAndUnselectedAlternatives() {
        val first = ChatConversation(
            id = "first",
            assistantId = "assistant",
            createdAtEpochMillis = 1,
            nodes = listOf(
                MessageNode("answer", listOf(
                    message("selected", "ordinary response"),
                    message("other-branch", "needle is in this branch"),
                )),
            ),
        )
        val second = ChatConversation("second", "assistant", createdAtEpochMillis = 1).append(
            message("user", "another NEEDLE here", ChatRole.USER), "question", 1,
        )

        val results = searchConversationMessages(listOf(first, second), "needle")

        assertEquals(listOf("first", "second"), results.map { it.conversation.id })
        assertEquals(1, results.first().alternativeIndex)
        assertEquals("other-branch", results.first().message.id)
        assertEquals(ChatRole.USER, results.last().message.role)
    }

    @Test
    fun snippetPreservesMatchAndMarksTruncatedContext() {
        val snippet = messageSearchSnippet("prefix ${"x".repeat(20)} Match ${"y".repeat(20)} suffix", "match", 8)

        assertTrue(snippet.startsWith("…"))
        assertTrue(snippet.contains("Match"))
        assertTrue(snippet.endsWith("…"))
    }

    @Test
    fun resultSelectsMatchingAlternativeForNavigation() {
        val conversation = ChatConversation(
            id = "branching",
            assistantId = "assistant",
            createdAtEpochMillis = 1,
            nodes = listOf(MessageNode("answer", listOf(
                message("a", "no hit"),
                message("b", "needle hit"),
            ))),
        )
        val result = searchConversationMessages(listOf(conversation), "needle").single()

        assertEquals(0, conversation.nodes.single().selectedIndex)
        assertEquals(1, result.selectMatchingBranch(2).nodes.single().selectedIndex)
    }

    @Test
    fun searchesVisibleToolResultsAndKeepsTheirMessageBranch() {
        val conversation = ChatConversation(
            id = "tool-history",
            assistantId = "assistant",
            createdAtEpochMillis = 1,
            nodes = listOf(MessageNode("assistant-node", listOf(
                ChatMessage(
                    id = "assistant-tools",
                    role = ChatRole.ASSISTANT,
                    parts = listOf(ChatPart.Tool(
                        callId = "call-1",
                        name = "search_web",
                        inputJson = """{"query":"needle"}""",
                        output = """{"title":"needle result"}""",
                    )),
                    createdAtEpochMillis = 2,
                ),
            ))),
        )

        val result = searchConversationMessages(listOf(conversation), "needle").single()

        assertEquals("assistant-tools", result.message.id)
        assertEquals("assistant-node", result.nodeId)
        assertTrue(result.snippet.contains("needle"))
    }

    @Test
    fun searchesAttachmentNamesWithoutIncludingPrivatePathInSnippet() {
        val conversation = ChatConversation(
            id = "attachment-history",
            assistantId = "assistant",
            createdAtEpochMillis = 1,
            nodes = listOf(MessageNode("user-node", listOf(
                ChatMessage(
                    id = "attachment-message",
                    role = ChatRole.USER,
                    parts = listOf(ChatPart.Document(
                        uri = "file:///private/app/attachments/quarterly-needle.pdf?access=secret",
                        fileName = "quarterly-needle.pdf",
                        mimeType = "application/pdf",
                    )),
                    createdAtEpochMillis = 2,
                ),
            ))),
        )

        val result = searchConversationMessages(listOf(conversation), "needle").single()

        assertEquals("quarterly-needle.pdf", result.snippet)
        assertFalse(result.snippet.contains("/private"))
        assertFalse(result.snippet.contains("access=secret"))
    }

    @Test
    fun scrollTargetResolvesOnlyInOwningConversationAndNode() {
        val conversation = ChatConversation(
            id = "target",
            assistantId = "assistant",
            createdAtEpochMillis = 1,
            nodes = listOf(
                MessageNode("first", listOf(message("m1", "one"))),
                MessageNode("second", listOf(message("m2", "needle"))),
            ),
        )
        val result = searchConversationMessages(listOf(conversation), "needle").single()
        val target = result.scrollTarget(7)

        assertEquals(1, conversation.messageNodeIndex(target))
        assertEquals(null, conversation.copy(id = "other").messageNodeIndex(target))
        assertEquals(null, conversation.copy(nodes = conversation.nodes.dropLast(1)).messageNodeIndex(target))
    }

    private fun message(id: String, text: String, role: ChatRole = ChatRole.ASSISTANT) =
        ChatMessage(id, role, listOf(ChatPart.Text(text)), createdAtEpochMillis = 1)
}
