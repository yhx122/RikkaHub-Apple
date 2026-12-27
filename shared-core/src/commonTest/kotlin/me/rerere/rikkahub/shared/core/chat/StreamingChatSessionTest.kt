package me.rerere.rikkahub.shared.core.chat

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.provider.ChatStreamEvent
import me.rerere.rikkahub.shared.core.provider.ChatStreamTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamingChatSessionTest {
    @Test
    fun updateConfigKeepsExistingMessages() = runTest {
        val user = ChatMessage("user", ChatRole.USER, listOf(ChatPart.Text("kept")), 1)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(MessageNode("user-node", listOf(user))),
            createdAtEpochMillis = 1,
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )

        assertTrue(session.updateConfig(ConversationConfig(providerId = "profile", modelId = "model")))
        assertEquals(listOf(user), session.snapshot.value.conversation.selectedMessages)
        assertEquals("profile", session.snapshot.value.conversation.config?.providerId)
    }

    @Test
    fun selectBranchChangesOnlyTheSelectedAlternative() = runTest {
        val first = ChatMessage("first", ChatRole.ASSISTANT, listOf(ChatPart.Text("first")), 1)
        val second = ChatMessage("second", ChatRole.ASSISTANT, listOf(ChatPart.Text("second")), 2)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(MessageNode("answer-node", listOf(first, second), selectedIndex = 0)),
            createdAtEpochMillis = 1,
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )

        assertTrue(session.selectBranch("answer-node", 1))
        assertEquals("second", session.snapshot.value.conversation.selectedMessages.single().textContent())
        assertEquals(2, session.snapshot.value.conversation.nodes.single().alternatives.size)
    }

    @Test
    fun sendPersistsStreamedTextReasoningAndUsageWithUserContext() = runTest {
        var contextSeen: List<ChatMessage>? = null
        val transport = ChatStreamTransport { _, messages ->
            contextSeen = messages
            flow {
                emit(ChatStreamEvent.ReasoningDelta("thinking"))
                emit(ChatStreamEvent.TextDelta("answer"))
                emit(ChatStreamEvent.Usage(ChatUsage(promptTokens = 4, completionTokens = 2, totalTokens = 6)))
                emit(ChatStreamEvent.Finished("stop"))
            }
        }
        var nextId = 0
        var now = 100L
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            nowMillis = { now++ },
            newId = { "id-${nextId++}" },
        )

        session.send(listOf(ChatPart.Text("question")))!!.join()

        val snapshot = session.snapshot.value
        assertFalse(snapshot.isGenerating)
        assertNull(snapshot.errorMessage)
        assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT), snapshot.conversation.selectedMessages.map { it.role })
        assertEquals("question", contextSeen?.single()?.textContent())
        assertEquals("answer", snapshot.conversation.selectedMessages.last().textContent())
        assertEquals("thinking", snapshot.conversation.selectedMessages.last().reasoningContent())
        assertEquals(6, snapshot.conversation.selectedMessages.last().usage?.totalTokens)
        assertNotNull(snapshot.conversation.selectedMessages.last().finishedAtEpochMillis)
    }

    @Test
    fun regenerateAddsAndSelectsAnAlternativeAtTheExistingAssistantNode() = runTest {
        val originalUser = ChatMessage(
            id = "user-message",
            role = ChatRole.USER,
            parts = listOf(ChatPart.Text("question")),
            createdAtEpochMillis = 1,
        )
        val originalAnswer = ChatMessage(
            id = "old-answer",
            role = ChatRole.ASSISTANT,
            parts = listOf(ChatPart.Text("old")),
            createdAtEpochMillis = 2,
        )
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("user-node", listOf(originalUser)),
                MessageNode("answer-node", listOf(originalAnswer)),
            ),
            createdAtEpochMillis = 1,
        )
        val transport = ChatStreamTransport { _, messages ->
            assertEquals("question", messages.single().textContent())
            flow { emit(ChatStreamEvent.TextDelta("new")) }
        }
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = transport,
            nowMillis = { 10 },
            newId = { "new-answer" },
        )

        session.regenerateLastAnswer()!!.join()

        val answerNode = session.snapshot.value.conversation.nodes.last()
        assertEquals(2, answerNode.alternatives.size)
        assertEquals(1, answerNode.selectedIndex)
        assertEquals("new", answerNode.selected?.textContent())
        assertEquals("old", answerNode.alternatives.first().textContent())
    }

    @Test
    fun stopKeepsThePartialAnswerAndClearsGeneratingState() = runTest {
        val transport = ChatStreamTransport { _, _ ->
            flow {
                emit(ChatStreamEvent.TextDelta("partial"))
                awaitCancellation()
            }
        }
        var nextId = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            nowMillis = { 10 },
            newId = { "stop-${nextId++}" },
        )

        session.send(listOf(ChatPart.Text("question")))
        runCurrent()
        assertTrue(session.snapshot.value.isGenerating)

        session.stop()
        advanceUntilIdle()

        val snapshot = session.snapshot.value
        assertFalse(snapshot.isGenerating)
        assertTrue(snapshot.wasStopped)
        assertEquals("partial", snapshot.conversation.selectedMessages.last().textContent())
    }
}
