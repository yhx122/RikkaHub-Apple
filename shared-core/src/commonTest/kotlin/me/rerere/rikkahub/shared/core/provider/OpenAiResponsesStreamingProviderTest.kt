package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OpenAiResponsesStreamingProviderTest {
    @Test
    fun customAuthorizationOverridesGeneratedBearerWithoutDuplicateHeader() = runTest {
        var values: List<String>? = null
        val client = HttpClient(MockEngine { request ->
            values = request.headers.getAll(HttpHeaders.Authorization)
            respond(ByteReadChannel("data: {\"type\":\"response.completed\",\"response\":{\"usage\":{\"input_tokens\":0,\"output_tokens\":0}}}\n\n".encodeToByteArray()),
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            OpenAiResponsesStreamingProvider(client).stream(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1", apiKey = "generated", model = "test", messages = emptyList(),
                    headers = mapOf("AUTHORIZATION" to "Bearer custom"),
                ),
            ).toList()
            assertEquals(listOf("Bearer custom"), values)
        } finally { client.close() }
    }

    @Test
    fun endToEndUsesResponsesEndpointBodyHeadersAndDecodesTextToolsAndUsage() = runTest {
        var capturedUrl = ""
        var authorization: String? = null
        var clientHeader: String? = null
        var body: kotlinx.serialization.json.JsonObject? = null
        val eventStream = buildString {
            append("data: {\"type\":\"response.output_text.delta\",\"item_id\":\"msg-1\",\"delta\":\"Hi\"}\n\n")
            append("data: {\"type\":\"response.output_item.added\",\"output_index\":2,\"item\":{\"type\":\"function_call\",\"id\":\"item-2\",\"call_id\":\"call-2\",\"name\":\"lookup\",\"arguments\":\"\"}}\n\n")
            append("data: {\"type\":\"response.function_call_arguments.delta\",\"output_index\":2,\"item_id\":\"item-2\",\"delta\":\"{}\"}\n\n")
            append("data: {\"type\":\"response.completed\",\"response\":{\"usage\":{\"input_tokens\":5,\"output_tokens\":2,\"input_tokens_details\":{\"cached_tokens\":1}}}}\n\n")
        }
        val client = HttpClient(MockEngine { request ->
            capturedUrl = request.url.toString()
            authorization = request.headers[HttpHeaders.Authorization]
            clientHeader = request.headers["X-App"]
            body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond(ByteReadChannel(eventStream.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val events = OpenAiResponsesStreamingProvider(client).stream(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = "secret",
                    model = "gpt-test",
                    messages = listOf(
                        ChatMessage(role = ChatRole.SYSTEM, parts = listOf(ChatPart.Text("Be concise")), createdAtEpochMillis = 1),
                        ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("Hello")), createdAtEpochMillis = 2),
                    ),
                    maxTokens = 128,
                    includeUsage = true,
                    tools = listOf(OpenAiToolDefinition("lookup", "Look up a fact", """{"type":"object","properties":{}}""")),
                    headers = mapOf("X-App" to "rikkahub"),
                ),
            ).toList()

            assertEquals("https://api.example.test/v1/responses", capturedUrl)
            assertEquals("Bearer secret", authorization)
            assertEquals("rikkahub", clientHeader)
            assertEquals("Be concise", body?.get("instructions")?.jsonPrimitive?.content)
            assertEquals("false", body?.get("store")?.jsonPrimitive?.content)
            assertEquals("true", body?.get("stream")?.jsonPrimitive?.content)
            assertEquals(null, body?.get("stream_options"))
            assertEquals("gpt-test", body?.get("model")?.jsonPrimitive?.content)
            assertEquals("128", body?.get("max_output_tokens")?.jsonPrimitive?.content)
            assertEquals("Hello", body?.get("input")?.jsonArray?.single()?.jsonObject?.get("content")?.jsonPrimitive?.content)
            val tool = body?.get("tools")?.jsonArray?.single()?.jsonObject
            assertEquals("function", tool?.get("type")?.jsonPrimitive?.content)
            assertEquals("lookup", tool?.get("name")?.jsonPrimitive?.content)
            assertEquals("false", tool?.get("strict")?.jsonPrimitive?.content)
            assertEquals(
                listOf(
                    ChatStreamEvent.TextDelta("Hi"),
                    ChatStreamEvent.ToolCallDelta(2, "call-2", "lookup", ""),
                    ChatStreamEvent.ToolCallDelta(2, "call-2", null, "{}"),
                    ChatStreamEvent.Usage(ChatUsage(5, 2, 1, 7)),
                    ChatStreamEvent.Finished("completed"),
                ),
                events,
            )
        } finally { client.close() }
    }

    @Test
    fun endpointSuffixIsPreservedAndChatCompletionSuffixIsReplaced() {
        val client = HttpClient(MockEngine { error("No request expected") })
        try {
            val provider = OpenAiResponsesStreamingProvider(client)
            assertEquals("https://api.example.test/v1/responses", provider.endpointUrl("https://api.example.test/v1"))
            assertEquals("https://proxy.test/custom/responses", provider.endpointUrl("https://proxy.test/custom/responses"))
            assertEquals("https://api.example.test/v1/responses", provider.endpointUrl("https://api.example.test/v1/chat/completions"))
        } finally { client.close() }
    }

    @Test
    fun statusErrorsStaySafeAndUnsupportedPartsAreRejectedBeforeNetwork() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("private response body", HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = OpenAiResponsesStreamingProvider(client)
            val request = OpenAiCompatibleRequest("https://api.example.test/v1", "key", "gpt", emptyList())
            val httpError = assertFailsWith<ProviderHttpException> { provider.stream(request).toList() }
            assertEquals(429, httpError.statusCode)
            assertEquals("Provider request failed (HTTP 429)", httpError.message)
            assertEquals(1, requests)

            assertFailsWith<ProviderRequestException> {
                provider.stream(request.copy(messages = listOf(ChatMessage(
                    role = ChatRole.USER,
                    parts = listOf(ChatPart.Audio("file:///voice.m4a", "audio/mp4")),
                    createdAtEpochMillis = 1,
                )))).toList()
            }
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun convertsAssistantToolHistoryAndToolResultsToResponsesInputItems() {
        val client = HttpClient(MockEngine { error("No request expected") })
        try {
            val compatible = OpenAiCompatibleStreamingProvider(client)
            val provider = OpenAiResponsesStreamingProvider(client)
            val base = compatible.encodeRequestBody(OpenAiCompatibleRequest(
                baseUrl = "https://api.example.test/v1",
                apiKey = null,
                model = "gpt-test",
                messages = listOf(
                    ChatMessage(role = ChatRole.ASSISTANT, parts = listOf(ChatPart.Tool("call-1", "lookup", "{}", "ok")), createdAtEpochMillis = 1),
                    ChatMessage(role = ChatRole.TOOL, parts = listOf(ChatPart.Text("result")), toolCallId = "call-1", createdAtEpochMillis = 2),
                ),
            ))
            val input = provider.encodeRequestBody(base)["input"]!!.jsonArray
            assertEquals("function_call", input[0].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("call-1", input[0].jsonObject["call_id"]!!.jsonPrimitive.content)
            assertEquals("function_call_output", input[1].jsonObject["type"]!!.jsonPrimitive.content)
            // The explicit ChatRole.TOOL turn is canonical when it coexists with an
            // embedded assistant snapshot of the same call result.
            assertEquals("result", input[1].jsonObject["output"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun responsesInputPreservesMcpRasterDataUriMimeAndPayload() {
        val client = HttpClient(MockEngine { error("No request expected") })
        try {
            val compatible = OpenAiCompatibleStreamingProvider(client)
            val responses = OpenAiResponsesStreamingProvider(client)
            val base = compatible.encodeRequestBody(OpenAiCompatibleRequest(
                baseUrl = "https://api.example.test/v1",
                apiKey = null,
                model = "gpt-test",
                messages = listOf(ChatMessage(
                    role = ChatRole.USER,
                    parts = listOf(ChatPart.Image("data:image/webp;base64,UklGRg==")),
                    createdAtEpochMillis = 1,
                )),
            ))

            val input = responses.encodeRequestBody(base)["input"]!!.jsonArray
            val image = input.single().jsonObject["content"]!!.jsonArray.single().jsonObject
            assertEquals("input_image", image["type"]!!.jsonPrimitive.content)
            assertEquals("data:image/webp;base64,UklGRg==", image["image_url"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun convertsMultipleParallelToolCallsAndTheirResultsInMatchingOrder() {
        val client = HttpClient(MockEngine { error("No request expected") })
        try {
            val compatible = OpenAiCompatibleStreamingProvider(client)
            val provider = OpenAiResponsesStreamingProvider(client)
            val messages = listOf(
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    parts = listOf(
                        ChatPart.Tool("call-a", "lookup", "{\"city\":\"Paris\"}", "Paris result"),
                        ChatPart.Tool("call-b", "lookup", "{\"city\":\"Rome\"}", "Rome result"),
                    ),
                    createdAtEpochMillis = 1,
                ),
                ChatMessage(role = ChatRole.TOOL, parts = listOf(ChatPart.Text("Paris result")), toolCallId = "call-a", createdAtEpochMillis = 2),
                ChatMessage(role = ChatRole.TOOL, parts = listOf(ChatPart.Text("Rome result")), toolCallId = "call-b", createdAtEpochMillis = 3),
            )

            val chatBody = compatible.encodeRequestBody(
                OpenAiCompatibleRequest("https://api.example.test/v1", null, "gpt-test", messages),
            )
            val input = provider.encodeRequestBody(chatBody)["input"]!!.jsonArray

            assertEquals(listOf("function_call", "function_call", "function_call_output", "function_call_output"),
                input.map { it.jsonObject["type"]!!.jsonPrimitive.content })
            assertEquals(listOf("call-a", "call-b", "call-a", "call-b"),
                input.map { it.jsonObject["call_id"]!!.jsonPrimitive.content })
            assertEquals(listOf("Paris result", "Rome result"), listOf(input[2], input[3]).map {
                it.jsonObject["output"]!!.jsonPrimitive.content
            })
        } finally { client.close() }
    }
}
