package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.SseEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class OpenAiResponsesEventDecoderTest {
    @Test
    fun decodesTextAndReasoningDeltas() {
        val decoder = OpenAiResponsesEventDecoder()
        assertEquals(listOf(ChatStreamEvent.TextDelta("hello")), decoder.accept(SseEvent("""{"type":"response.output_text.delta","delta":"hello"}""")))
        assertEquals(listOf(ChatStreamEvent.ReasoningDelta("checking")), decoder.accept(SseEvent("""{"type":"response.reasoning_summary_text.delta","delta":"checking"}""")))
    }

    @Test
    fun mapsFunctionCallEventsAndAvoidsDuplicatingFinalArguments() {
        val decoder = OpenAiResponsesEventDecoder()
        val started = decoder.accept(SseEvent("""{"type":"response.output_item.added","output_index":2,"item":{"type":"function_call","id":"item-1","call_id":"call-1","name":"search_web","arguments":""}}"""))
        assertEquals(listOf(ChatStreamEvent.ToolCallDelta(2, "call-1", "search_web", "")), started)
        assertEquals(listOf(ChatStreamEvent.ToolCallDelta(2, "call-1", null, "{\"query\":")), decoder.accept(SseEvent("""{"type":"response.function_call_arguments.delta","item_id":"item-1","delta":"{\"query\":"}""")))
        assertEquals(listOf(ChatStreamEvent.ToolCallDelta(2, "call-1", null, "\"hi\"}")), decoder.accept(SseEvent("""{"type":"response.function_call_arguments.delta","item_id":"item-1","delta":"\"hi\"}"}""")))
        assertEquals(emptyList(), decoder.accept(SseEvent("""{"type":"response.function_call_arguments.done","item_id":"item-1","arguments":"{\"query\":\"hi\"}"}""")))
        assertEquals(
            listOf(ChatStreamEvent.Usage(ChatUsage(4, 3, 1, 7)), ChatStreamEvent.Finished("completed")),
            decoder.accept(SseEvent("""{"type":"response.completed","response":{"usage":{"input_tokens":4,"output_tokens":3,"input_tokens_details":{"cached_tokens":1}}}}""")),
        )
        assertEquals(emptyList(), decoder.accept(SseEvent("""{"type":"response.output_text.delta","delta":"late"}""")))
    }

    @Test
    fun completedFunctionCallCanSendArgumentsWhenNoDeltaArrived() {
        val decoder = OpenAiResponsesEventDecoder()
        decoder.accept(SseEvent("""{"type":"response.output_item.added","output_index":0,"item":{"type":"function_call","id":"item","name":"tool","arguments":""}}"""))
        assertEquals(listOf(ChatStreamEvent.ToolCallDelta(0, "item", null, "{}")), decoder.accept(SseEvent("""{"type":"response.function_call_arguments.done","item_id":"item","arguments":"{}"}""")))
    }

    @Test
    fun rejectsProviderFailureAndMalformedEventsWithoutExposingPayload() {
        val decoder = OpenAiResponsesEventDecoder()
        val error = assertFailsWith<ProviderStreamException> {
            decoder.accept(SseEvent("""{"type":"response.failed","response":{"error":{"message":"private detail"}}}"""))
        }
        kotlin.test.assertEquals("Provider returned an invalid streaming response", error.message)
        assertFailsWith<ProviderStreamException> { OpenAiResponsesEventDecoder().accept(SseEvent("not-json")) }
        assertIs<ChatStreamEvent.Finished>(OpenAiResponsesEventDecoder().accept(SseEvent("[DONE]")).single())
    }
}
