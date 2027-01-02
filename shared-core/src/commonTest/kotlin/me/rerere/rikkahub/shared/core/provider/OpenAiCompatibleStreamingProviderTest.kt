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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OpenAiCompatibleStreamingProviderTest {
    @Test
    fun customAuthorizationOverridesGeneratedBearerWithoutDuplicateHeader() = runTest {
        var values: List<String>? = null
        val client = HttpClient(MockEngine { request ->
            values = request.headers.getAll(HttpHeaders.Authorization)
            respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            OpenAiCompatibleStreamingProvider(client).stream(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1", apiKey = "generated", model = "test", messages = emptyList(),
                    headers = mapOf("authorization" to "Bearer custom"),
                ),
            ).toList()
            assertEquals(listOf("Bearer custom"), values)
        } finally { client.close() }
    }

    @Test
    fun encodesExplicitReasoningEffortAndLeavesAutoAtProviderDefault() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            fun body(level: ReasoningLevel) = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "o-test",
                    messages = emptyList(),
                    reasoningLevel = level,
                ),
            )

            assertEquals("high", body(ReasoningLevel.HIGH)["reasoning_effort"]!!.jsonPrimitive.content)
            assertEquals("none", body(ReasoningLevel.OFF)["reasoning_effort"]!!.jsonPrimitive.content)
            assertEquals(null, body(ReasoningLevel.AUTO)["reasoning_effort"])
        } finally { client.close() }
    }

    @Test
    fun encodesOptionalOpenAiSamplingParameters() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            val body = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "o-test",
                    messages = emptyList(),
                    temperature = 0.4,
                    topP = 0.8,
                    maxTokens = 512,
                ),
            )
            assertEquals(0.4, body["temperature"]!!.jsonPrimitive.doubleOrNull)
            assertEquals(0.8, body["top_p"]!!.jsonPrimitive.doubleOrNull)
            assertEquals(512, body["max_tokens"]!!.jsonPrimitive.intOrNull)
            assertEquals(null, provider.encodeRequestBody(
                OpenAiCompatibleRequest("https://api.example.test/v1", null, "o-test", emptyList()),
            )["top_p"])
        } finally { client.close() }
    }

    @Test
    fun omitsUsageStreamOptionForMistralCompatibility() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            val mistral = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.mistral.ai/v1",
                    apiKey = null,
                    model = "mistral-large-latest",
                    messages = emptyList(),
                    includeUsage = true,
                ),
            )
            val other = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://proxy.example.test/v1",
                    apiKey = null,
                    model = "compatible-model",
                    messages = emptyList(),
                    includeUsage = true,
                ),
            )

            assertEquals(null, mistral["stream_options"])
            assertEquals("true", other["stream_options"]!!.jsonObject["include_usage"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun mergesAssistantCustomBodyIntoGeneratedRequestRecursively() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            val body = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "compatible-model",
                    messages = emptyList(),
                    customBody = Json.parseToJsonElement(
                        """{"metadata":{"client":"assistant","nested":{"custom":true}},"custom_flag":17}""",
                    ).jsonObject,
                ),
            )
            val metadata = body["metadata"]!!.jsonObject
            assertEquals("assistant", metadata["client"]!!.jsonPrimitive.content)
            assertEquals("true", metadata["nested"]!!.jsonObject["custom"]!!.jsonPrimitive.content)
            assertEquals("17", body["custom_flag"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun encodesValidatedLocalTextDocumentWithFilenameAndContent() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val resolver = LocalDocumentResolver { uri, expectedMime ->
                assertEquals("file:///private/notes.md", uri)
                assertEquals("text/markdown", expectedMime)
                ResolvedDocumentPayload("# Plan\nship it".encodeToByteArray(), "text/markdown")
            }
            val provider = OpenAiCompatibleStreamingProvider(client, documentResolver = resolver)
            val body = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = listOf(ChatMessage(
                        role = ChatRole.USER,
                        parts = listOf(ChatPart.Document("file:///private/notes.md", "notes.md", "text/markdown")),
                        createdAtEpochMillis = 1,
                    )),
                ),
            )
            val content = body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonPrimitive.content
            assertEquals("Attached document: notes.md\n--- document text ---\n# Plan\nship it\n--- end document ---", content)
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectsBinaryDocumentWithTypedSafeProblem() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(
                client,
                documentResolver = LocalDocumentResolver { _, _ -> ResolvedDocumentPayload(byteArrayOf(0, 1, 2), "application/pdf") },
            )
            val error = assertFailsWith<ProviderRequestException> {
                provider.encodeRequestBody(
                    OpenAiCompatibleRequest(
                        baseUrl = "https://api.example.test/v1",
                        apiKey = null,
                        model = "test-model",
                        messages = listOf(ChatMessage(
                            role = ChatRole.USER,
                            parts = listOf(ChatPart.Document("file:///private/report.pdf", "report.pdf", "application/pdf")),
                            createdAtEpochMillis = 1,
                        )),
                    ),
                )
            }
            assertEquals(ProviderRequestProblem.UNSUPPORTED_DOCUMENT_FORMAT, error.problem)
            assertEquals("This document format cannot be sent as text", error.message)
        } finally {
            client.close()
        }
    }

    @Test
    fun resolverMaterializesLocalImageAndPreservesRemoteAndDataUrls() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val resolver = LocalImageResolver { uri, expectedMimeType ->
                assertEquals("image/heif", expectedMimeType)
                if (uri == "file://picked.png") ResolvedImage(byteArrayOf(1, 2, 3), "image/png") else null
            }
            val provider = OpenAiCompatibleStreamingProvider(client, imageResolver = resolver)
            val body = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = listOf(ChatMessage(
                        id = "images",
                        role = ChatRole.USER,
                        parts = listOf(
                            ChatPart.Image("file://picked.png", "image/heif"),
                            ChatPart.Image("https://example.test/remote.png"),
                            ChatPart.Image("data:image/jpeg;base64,AQ=="),
                        ),
                        createdAtEpochMillis = 1,
                    )),
                ),
            )
            val parts = body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray
            assertEquals("data:image/png;base64,AQID", parts[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("https://example.test/remote.png", parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("data:image/jpeg;base64,AQ==", parts[2].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun requestEncodingPreservesImagesAndOrderedToolResults() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            val body = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = listOf(
                        ChatMessage(
                            id = "user",
                            role = ChatRole.USER,
                            parts = listOf(ChatPart.Text("look"), ChatPart.Image("https://images.example.test/a.png")),
                            createdAtEpochMillis = 1,
                        ),
                        ChatMessage(
                            id = "assistant",
                            role = ChatRole.ASSISTANT,
                            parts = listOf(
                                ChatPart.Text("checking"),
                                ChatPart.Tool("call-1", "lookup", "{\"query\":\"weather\"}", output = "sunny"),
                                ChatPart.Tool("call-2", "lookup", "{\"query\":\"forecast\"}", output = "rainy"),
                                ChatPart.Text("It is sunny."),
                            ),
                            createdAtEpochMillis = 2,
                        ),
                    ),
                    tools = listOf(OpenAiToolDefinition("lookup", "Look something up", "{\"type\":\"object\"}")),
                )
            )

            val messages = body.getValue("messages").jsonArray
            assertEquals(listOf("user", "assistant", "tool", "tool", "assistant"), messages.map {
                it.jsonObject.getValue("role").jsonPrimitive.content
            })
            assertEquals(2, messages[0].jsonObject.getValue("content").jsonArray.size)
            assertEquals(
                listOf("call-1", "call-2"),
                messages[1].jsonObject.getValue("tool_calls").jsonArray.map {
                    it.jsonObject.getValue("id").jsonPrimitive.content
                },
            )
            assertEquals("call-1", messages[2].jsonObject.getValue("tool_call_id").jsonPrimitive.content)
            assertEquals("sunny", messages[2].jsonObject.getValue("content").jsonPrimitive.content)
            assertEquals("call-2", messages[3].jsonObject.getValue("tool_call_id").jsonPrimitive.content)
            assertEquals("rainy", messages[3].jsonObject.getValue("content").jsonPrimitive.content)
            assertEquals("It is sunny.", messages[4].jsonObject.getValue("content").jsonPrimitive.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun explicitToolResultMessageReplacesEmbeddedAssistantResult() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            val body = provider.encodeRequestBody(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = listOf(
                        ChatMessage(
                            id = "assistant",
                            role = ChatRole.ASSISTANT,
                            parts = listOf(ChatPart.Tool("call-1", "lookup", "{}", output = "embedded result")),
                            createdAtEpochMillis = 1,
                        ),
                        ChatMessage(
                            id = "tool-result",
                            role = ChatRole.TOOL,
                            parts = listOf(ChatPart.Text("authoritative result")),
                            toolCallId = "call-1",
                            createdAtEpochMillis = 2,
                        ),
                    ),
                ),
            )

            val messages = body.getValue("messages").jsonArray
            assertEquals(listOf("assistant", "tool"), messages.map {
                it.jsonObject.getValue("role").jsonPrimitive.content
            })
            assertEquals("call-1", messages[1].jsonObject.getValue("tool_call_id").jsonPrimitive.content)
            assertEquals("authoritative result", messages[1].jsonObject.getValue("content").jsonPrimitive.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun requestEncodingRejectsParallelToolCallsWithoutIds() {
        val client = HttpClient(MockEngine { error("The request encoder should not perform network I/O") })
        try {
            val provider = OpenAiCompatibleStreamingProvider(client)
            val error = assertFailsWith<ProviderRequestException> {
                provider.encodeRequestBody(
                    OpenAiCompatibleRequest(
                        baseUrl = "https://api.example.test/v1",
                        apiKey = null,
                        model = "test-model",
                        messages = listOf(
                            ChatMessage(
                                role = ChatRole.ASSISTANT,
                                parts = listOf(ChatPart.Tool("", "lookup", "{}", output = "done")),
                                createdAtEpochMillis = 1,
                            ),
                        ),
                    ),
                )
            }
            assertEquals(ProviderRequestProblem.MISSING_TOOL_CALL_ID, error.problem)
        } finally {
            client.close()
        }
    }

    @Test
    fun streamDecodesTextAndEmitsOnlyOneFinishEvent() = runTest {
        val eventStream = buildString {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"hello\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n")
            append("data: {\"choices\":[],\"usage\":{\"prompt_tokens\":2,\"completion_tokens\":1}}\n\n")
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
                    ChatStreamEvent.TextDelta("hello"),
                    ChatStreamEvent.Finished("stop"),
                    ChatStreamEvent.Usage(ChatUsage(promptTokens = 2, completionTokens = 1, totalTokens = 3)),
                ),
                events,
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun streamKeepsParallelToolCallIdsAndArgumentsInProviderOrder() = runTest {
        val eventStream = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call-a","function":{"name":"lookup","arguments":"{\"query\":\"Paris\"}"}},{"index":1,"id":"call-b","function":{"name":"weather","arguments":"{\"city\":\"Rome\"}"}}]}}]}

data: [DONE]

"""
        val client = HttpClient(MockEngine {
            respond(
                content = ByteReadChannel(eventStream.encodeToByteArray()),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            val toolCalls = OpenAiCompatibleStreamingProvider(client).stream(
                OpenAiCompatibleRequest(
                    baseUrl = "https://api.example.test/v1",
                    apiKey = null,
                    model = "test-model",
                    messages = emptyList(),
                ),
            ).toList().filterIsInstance<ChatStreamEvent.ToolCallDelta>()

            assertEquals(listOf(0, 1), toolCalls.map { it.index })
            assertEquals(listOf("call-a", "call-b"), toolCalls.map { it.callId })
            assertEquals(listOf("lookup", "weather"), toolCalls.map { it.name })
            assertEquals(listOf("{\"query\":\"Paris\"}", "{\"city\":\"Rome\"}"), toolCalls.map { it.arguments })
        } finally {
            client.close()
        }
    }
}
