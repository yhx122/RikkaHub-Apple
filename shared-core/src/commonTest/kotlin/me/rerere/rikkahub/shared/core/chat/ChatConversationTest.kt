package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatConversationTest {
    @Test
    fun appendingAlternativeSelectsItAndBranchSelectionRestoresPreviousAnswer() {
        val first = ChatMessage(id = "answer-1", role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Text("first")), createdAtEpochMillis = 1)
        val second = ChatMessage(id = "answer-2", role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Text("second")), createdAtEpochMillis = 2)
        val node = MessageNode(id = "assistant-node", alternatives = listOf(first))
            .upsert(second)

        assertEquals("second", node.selected?.textContent())
        assertEquals(1, node.selectedIndex)
        val restored = node.select(0)
        assertEquals("first", restored.selected?.textContent())
        assertEquals(0, restored.selectedIndex)
    }

    @Test
    fun streamDeltasUpdateTheSameAssistantMessageWithoutFlatteningReasoning() {
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            createdAtEpochMillis = 1,
        ).appendAssistantDelta("answer", "reply", "hello", 2)
            .appendReasoningDelta("answer", "reply", "checking", 3)
            .appendAssistantDelta("answer", "reply", " world", 4)

        val message = conversation.nodes.single().selected!!
        // Preserve the exact streamed text on either side of the reasoning part.
        assertEquals(listOf("hello", " world"), message.parts.filterIsInstance<ChatPart.Text>().map { it.text })
        assertEquals("hello world", message.parts.filterIsInstance<ChatPart.Text>().joinToString("") { it.text })
        assertEquals("hello\n world", message.textContent())
        assertEquals("checking", message.reasoningContent())
        assertEquals(4, conversation.updatedAtEpochMillis)
    }

    @Test
    fun conversationTreeRoundTripsThroughJson() {
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode(
                    id = "user-node",
                    alternatives = listOf(
                        ChatMessage(
                            id = "user-message",
                            role = ChatRole.USER,
                            parts = listOf(ChatPart.Text("hello"), ChatPart.Image("file://image.png", "image/png")),
                            createdAtEpochMillis = 10,
                        )
                    ),
                )
            ),
            createdAtEpochMillis = 10,
        )

        val encoded = Json.encodeToString(conversation)
        val decoded = Json.decodeFromString<ChatConversation>(encoded)
        assertEquals(conversation, decoded)
        assertTrue(decoded.selectedMessages.single().parts.last() is ChatPart.Image)
    }
}

class SseParserTest {
    @Test
    fun combinesDataAndIgnoresCommentsUntilBlankLineDispatch() {
        val parser = SseParser()
        assertNull(parser.acceptLine(": keep-alive"))
        assertNull(parser.acceptLine("event: delta"))
        assertNull(parser.acceptLine("id: 7"))
        assertNull(parser.acceptLine("data: {\"text\":"))
        assertNull(parser.acceptLine("data: \"hello\"}"))

        val event = parser.acceptLine("")
        assertEquals("delta", event?.event)
        assertEquals("7", event?.id)
        assertEquals("{\"text\":\n\"hello\"}", event?.data)
        assertNull(parser.finish())
    }

    @Test
    fun finishFlushesAnEventWhenTheStreamHasNoTrailingBlankLine() {
        val parser = SseParser()
        parser.acceptLine("data: [DONE]")
        assertEquals("[DONE]", parser.finish()?.data)
        assertNull(parser.finish())
    }
}
