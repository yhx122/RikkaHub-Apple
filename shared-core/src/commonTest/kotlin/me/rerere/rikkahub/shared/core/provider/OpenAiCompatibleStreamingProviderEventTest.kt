package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenAiCompatibleStreamingProviderEventTest {
    @Test
    fun streamDecodesReasoningToolCallAndCachedUsageDeltas() = runTest {
        val eventStream = buildString {
            append("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Let me check\"}}],\"usage\":null}\n\n")
            append("data: " + """{"choices":[{"delta":{"tool_calls":[{"index":2,"id":"call-7","function":{"name":"lookup","arguments":"{\"city\":\"Oslo\"}"}}]}}]}""" + "\n\n")
            append("data: {\"choices\":[],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":3,\"total_tokens\":13,\"prompt_tokens_details\":{\"cached_tokens\":4}}}\n\n")
            append("data: [DONE]\n\n")
        }
        val client = HttpClient(MockEngine {
            respond(
                content = ByteReadChannel(eventStream.encodeToByteArray()),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            val events = OpenAiCompatibleStreamingProvider(client).stream(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = emptyList(),
                )
            ).toList()

            assertEquals(
                listOf(
                    ChatStreamEvent.ReasoningDelta("Let me check"),
                    ChatStreamEvent.ToolCallDelta(
                        index = 2,
                        callId = "call-7",
                        name = "lookup",
                        arguments = "{\"city\":\"Oslo\"}",
                    ),
                    ChatStreamEvent.Usage(
                        ChatUsage(promptTokens = 10, completionTokens = 3, cachedTokens = 4, totalTokens = 13)
                    ),
                    ChatStreamEvent.Finished(null),
                ),
                events,
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun usageAndChoiceInSameEventEmitDeltaFinishThenUsage() = runTest {
        val eventStream = buildString {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"answer\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":8,\"completion_tokens\":2,\"total_tokens\":10,\"prompt_tokens_details\":null}}\n\n")
            append("data: [DONE]\n\n")
        }
        val client = HttpClient(MockEngine {
            respond(
                content = ByteReadChannel(eventStream.encodeToByteArray()),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            val events = OpenAiCompatibleStreamingProvider(client).stream(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = emptyList(),
                )
            ).toList()

            assertEquals(
                listOf(
                    ChatStreamEvent.TextDelta("answer"),
                    ChatStreamEvent.Finished("stop"),
                    ChatStreamEvent.Usage(ChatUsage(promptTokens = 8, completionTokens = 2, totalTokens = 10)),
                ),
                events,
            )
        } finally {
            client.close()
        }
    }
}
