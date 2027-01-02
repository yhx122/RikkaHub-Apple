package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NativeChatTransportTest {
    @Test
    fun reasoningLevelUsesAnthropicEffortAndGeminiThinkingBudgetWireFields() = runTest {
        val bodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            bodies += (request.body as TextContent).text
            val response = if (request.url.encodedPath.endsWith("/messages")) {
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n"
            } else {
                "data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n"
            }
            respond(ByteReadChannel(response.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
                NativeChatTransport(
                    client,
                    Vault,
                    profile(protocol, if (protocol == ProviderProtocol.GEMINI) "https://generativelanguage.googleapis.com" else "https://api.anthropic.test"),
                    reasoningLevel = ReasoningLevel.MEDIUM,
                ).stream(conversation(), messages()).toList()
            }

            val anthropic = Json.parseToJsonElement(bodies[0]).jsonObject
            assertEquals("adaptive", anthropic["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("medium", anthropic["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)

            val gemini = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals(2_000, gemini["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject["thinkingBudget"]!!.jsonPrimitive.content.toInt())
        } finally { client.close() }
    }

    @Test
    fun anthropicUsesMessagesEndpointKeyHeaderAndMapsTextUsageAndFinish() = runTest {
        val sse = """event: message_start
data: {"type":"message_start","message":{"usage":{"input_tokens":7,"cache_creation_input_tokens":2,"cache_read_input_tokens":4}}}

event: content_block_delta
data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"Hello"}}

event: message_delta
data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":3}}

""".trimIndent().replace("\n", "\r\n")
        var capturedUrl = ""
        var capturedKey: String? = null
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedKey = request.headers["x-api-key"]
            capturedBody = (request.body as TextContent).text
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val profile = profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test")
            val events = NativeChatTransport(client, Vault, profile).stream(conversation(), messages()).toList()
            assertEquals("https://api.anthropic.test/v1/messages", capturedUrl)
            assertEquals("secret", capturedKey)
            assertEquals(true, capturedBody.contains("\"model\":\"claude-test\""))
            assertEquals(
                listOf(ChatStreamEvent.TextDelta("Hello"),
                    ChatStreamEvent.Usage(ChatUsage(promptTokens = 7, completionTokens = 3, cachedTokens = 6)), ChatStreamEvent.Finished("end_turn")),
                events,
            )
        } finally { client.close() }
    }

    @Test
    fun geminiMapsThoughtAndTextInOrderWithUsage() = runTest {
        val sse = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Let me think.\",\"thought\":true},{\"text\":\"Hi\"}]},\"finishReason\":\"STOP\"}],\"usageMetadata\":{\"promptTokenCount\":4,\"candidatesTokenCount\":2,\"totalTokenCount\":6}}\n\n"
        var capturedUrl = ""
        var capturedKey: String? = null
        val client = HttpClient(MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedKey = request.headers["x-goog-api-key"]
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val events = NativeChatTransport(client, Vault, profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com")).stream(conversation(), messages()).toList()
            assertEquals("https://generativelanguage.googleapis.com/v1beta/models/claude-test:streamGenerateContent?alt=sse", capturedUrl)
            assertEquals("secret", capturedKey)
            assertEquals(listOf(ChatStreamEvent.ReasoningDelta("Let me think."), ChatStreamEvent.TextDelta("Hi"), ChatStreamEvent.Finished("STOP"),
                ChatStreamEvent.Usage(ChatUsage(promptTokens = 4, completionTokens = 2, totalTokens = 6))), events)
        } finally { client.close() }
    }

    @Test
    fun nativeProtocolsUseResolverForLocalImageParts() = runTest {
        val bodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            bodies += (request.body as io.ktor.http.content.TextContent).text
            val sse = if (request.url.encodedPath.contains("models/")) {
                "data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n"
            } else {
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n"
            }
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        val resolver = LocalImageResolver { uri, expectedMimeType ->
            assertEquals("image/heif", expectedMimeType)
            if (uri == "file://picked.png") ResolvedImage(byteArrayOf(1, 2, 3), expectedMimeType ?: "image/png") else null
        }
        try {
            for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
                val message = ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Image("file://picked.png", "image/heif")), createdAtEpochMillis = 1)
                NativeChatTransport(client, Vault, profile(protocol, "https://native.test"), imageResolver = resolver)
                    .stream(conversation(), listOf(message)).toList()
            }
            assertEquals(2, bodies.size)
            assertTrue(bodies.all { it.contains("AQID") && it.contains("image/heif") })
        } finally { client.close() }
    }

    @Test
    fun nativeProtocolsPreserveMcpRasterDataUriMimeAndPayload() = runTest {
        val bodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            bodies += (request.body as TextContent).text
            val sse = if (request.url.encodedPath.contains("models/")) {
                "data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n"
            } else {
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n"
            }
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        val dataUri = "data:image/webp;base64,UklGRg=="
        val message = ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Image(dataUri)), createdAtEpochMillis = 1)
        try {
            for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
                NativeChatTransport(client, Vault, profile(protocol, "https://native.test"))
                    .stream(conversation(), listOf(message)).toList()
            }
            val anthropic = Json.parseToJsonElement(bodies[0]).jsonObject["messages"]!!.jsonArray.single()
                .jsonObject["content"]!!.jsonArray.single().jsonObject["source"]!!.jsonObject
            assertEquals("image/webp", anthropic["media_type"]!!.jsonPrimitive.content)
            assertEquals("UklGRg==", anthropic["data"]!!.jsonPrimitive.content)

            val gemini = Json.parseToJsonElement(bodies[1]).jsonObject["contents"]!!.jsonArray.single()
                .jsonObject["parts"]!!.jsonArray.single().jsonObject["inlineData"]!!.jsonObject
            assertEquals("image/webp", gemini["mimeType"]!!.jsonPrimitive.content)
            assertEquals("UklGRg==", gemini["data"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun nativeProtocolsEncodeValidatedLocalTextDocumentsAsText() = runTest {
        val bodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            bodies += (request.body as TextContent).text
            val sse = if (request.url.encodedPath.contains("models/")) {
                "data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n"
            } else {
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n"
            }
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        val resolver = LocalDocumentResolver { uri, expectedMediaType ->
            assertEquals("file:///private/notes.md", uri)
            assertEquals("text/markdown", expectedMediaType)
            ResolvedDocumentPayload("# Plan\nship it".encodeToByteArray(), "text/markdown")
        }
        try {
            for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
                val message = ChatMessage(
                    role = ChatRole.USER,
                    parts = listOf(ChatPart.Document("file:///private/notes.md", "notes.md", "text/markdown")),
                    createdAtEpochMillis = 1,
                )
                NativeChatTransport(client, Vault, profile(protocol, "https://native.test"), documentResolver = resolver)
                    .stream(conversation(), listOf(message)).toList()
            }
            assertEquals(2, bodies.size)
            assertTrue(bodies.all {
                it.contains("Attached document: notes.md") && it.contains("# Plan") && it.contains("ship it")
            })
        } finally {
            client.close()
        }
    }

    @Test
    fun anthropicSendsToolSchemaAndPriorCallResultAndStreamsToolArgumentDeltas() = runTest {
        val sse = """event: content_block_start
data: {"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"call-new","name":"lookup","input":{}}}

event: content_block_delta
data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"city\":"}}

event: content_block_delta
data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"\"Paris\"}"}}

event: content_block_stop
data: {"type":"content_block_stop","index":2}

event: message_delta
data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}

""".trimIndent().replace("\n", "\r\n")
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val events = NativeChatTransport(
                client,
                Vault,
                profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test"),
                tools = listOf(OpenAiToolDefinition("lookup", "Look up", "{\"type\":\"object\"}")),
            ).stream(conversation(), completedToolHistory()).toList()

            val body = Json.parseToJsonElement(capturedBody).jsonObject
            val schema = body["tools"]!!.jsonArray.single().jsonObject
            assertEquals("lookup", schema["name"]!!.jsonPrimitive.content)
            assertEquals("object", schema["input_schema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            val assistantParts = body["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
            val toolUse = assistantParts.single().jsonObject
            assertEquals("tool_use", toolUse["type"]!!.jsonPrimitive.content)
            assertEquals("call-old", toolUse["id"]!!.jsonPrimitive.content)
            assertEquals("Rome", toolUse["input"]!!.jsonObject["city"]!!.jsonPrimitive.content)
            val toolResult = body["messages"]!!.jsonArray[2].jsonObject["content"]!!.jsonArray.single().jsonObject
            assertEquals("tool_result", toolResult["type"]!!.jsonPrimitive.content)
            assertEquals("call-old", toolResult["tool_use_id"]!!.jsonPrimitive.content)
            assertEquals("Found it", toolResult["content"]!!.jsonPrimitive.content)
            assertEquals(
                listOf(
                    ChatStreamEvent.ToolCallDelta(2, "call-new", "lookup", ""),
                    ChatStreamEvent.ToolCallDelta(2, null, null, "{\"city\":"),
                    ChatStreamEvent.ToolCallDelta(2, null, null, "\"Paris\"}"),
                    ChatStreamEvent.Finished("tool_use"),
                ),
                events,
            )
        } finally { client.close() }
    }

    @Test
    fun geminiSendsToolSchemaAndPriorCallResultAndStreamsFunctionCall() = runTest {
        val sse = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"functionCall\":{\"id\":\"call-new\",\"name\":\"lookup\",\"args\":{\"city\":\"Paris\"}}}]},\"finishReason\":\"STOP\"}]}\n\n"
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val events = NativeChatTransport(
                client,
                Vault,
                profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"),
                tools = listOf(OpenAiToolDefinition("lookup", "Look up", "{\"type\":\"object\"}")),
            ).stream(conversation(), completedToolHistory()).toList()

            val body = Json.parseToJsonElement(capturedBody).jsonObject
            val declaration = body["tools"]!!.jsonArray.single().jsonObject["functionDeclarations"]!!.jsonArray.single().jsonObject
            assertEquals("lookup", declaration["name"]!!.jsonPrimitive.content)
            assertEquals("Look up", declaration["description"]!!.jsonPrimitive.content)
            assertEquals("object", declaration["parameters"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals(null, body["generationConfig"])
            val functionCall = body["contents"]!!.jsonArray[1].jsonObject["parts"]!!.jsonArray.single().jsonObject["functionCall"]!!.jsonObject
            assertEquals("call-old", functionCall["id"]!!.jsonPrimitive.content)
            assertEquals("Rome", functionCall["args"]!!.jsonObject["city"]!!.jsonPrimitive.content)
            val functionResponse = body["contents"]!!.jsonArray[2].jsonObject["parts"]!!.jsonArray.single().jsonObject["functionResponse"]!!.jsonObject
            assertEquals("call-old", functionResponse["id"]!!.jsonPrimitive.content)
            assertEquals("Found it", functionResponse["response"]!!.jsonObject["result"]!!.jsonPrimitive.content)
            assertEquals(
                listOf(ChatStreamEvent.ToolCallDelta(0, "call-new", "lookup", "{\"city\":\"Paris\"}"), ChatStreamEvent.Finished("STOP")),
                events,
            )
        } finally { client.close() }
    }

    @Test
    fun anthropicMarksRejectedToolResultAsError() = runTest {
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(ByteReadChannel("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val rejectedHistory = listOf(
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    parts = listOf(ChatPart.Tool("call-denied", "lookup", "{}", output = "{\"error\":\"tool_not_executed\"}")),
                    createdAtEpochMillis = 1,
                ),
                ChatMessage(
                    role = ChatRole.TOOL,
                    parts = listOf(ChatPart.Text("{\"error\":\"tool_not_executed\"}")),
                    createdAtEpochMillis = 2,
                    toolCallId = "call-denied",
                ),
            )
            NativeChatTransport(client, Vault, profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test"))
                .stream(conversation(), rejectedHistory).toList()

            val result = Json.parseToJsonElement(capturedBody).jsonObject["messages"]!!.jsonArray[1]
                .jsonObject["content"]!!.jsonArray.single().jsonObject
            assertEquals("tool_result", result["type"]!!.jsonPrimitive.content)
            assertEquals("call-denied", result["tool_use_id"]!!.jsonPrimitive.content)
            assertEquals("true", result["is_error"]!!.jsonPrimitive.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun anthropicDoesNotMarkSuccessfulDomainErrorFieldAsToolFailure() = runTest {
        val output = "{\"error\":\"not_found\",\"source\":\"catalog\"}"
        val history = listOf(
            ChatMessage(
                role = ChatRole.ASSISTANT,
                parts = listOf(ChatPart.Tool("call-miss", "lookup", "{}", output = output)),
                createdAtEpochMillis = 1,
            ),
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text(output)),
                createdAtEpochMillis = 2,
                toolCallId = "call-miss",
            ),
        )
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(
                ByteReadChannel("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n".encodeToByteArray()),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            NativeChatTransport(client, Vault, profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test"))
                .stream(conversation(), history).toList()

            val result = Json.parseToJsonElement(capturedBody).jsonObject["messages"]!!.jsonArray[1]
                .jsonObject["content"]!!.jsonArray.single().jsonObject
            assertEquals("{\"error\":\"not_found\",\"source\":\"catalog\"}", result["content"]!!.jsonPrimitive.content)
            assertEquals(null, result["is_error"])
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiSynthesizesDistinctIdsWhenFunctionCallIdsAreOmitted() = runTest {
        val sse = "data: {\"responseId\":\"resp-1\",\"candidates\":[{\"content\":{\"parts\":[{\"functionCall\":{\"name\":\"lookup\",\"args\":{}}},{\"functionCall\":{\"name\":\"lookup\",\"args\":{}}}]},\"finishReason\":\"STOP\"}]}\n\n"
        val client = HttpClient(MockEngine {
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val calls = NativeChatTransport(
                client,
                Vault,
                profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"),
            ).stream(conversation(), messages()).toList().filterIsInstance<ChatStreamEvent.ToolCallDelta>()

            assertEquals(2, calls.size)
            assertEquals(listOf("resp-1:tool-0", "resp-1:tool-1"), calls.map { it.callId })
            assertTrue(calls.all { it.name == "lookup" })
        } finally { client.close() }
    }

    @Test
    fun geminiKeepsSynthesizedIdStableAcrossChunksAndScopesFallbackToRequest() = runTest {
        val sse = listOf(
            """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"lookup","args":{"q":"par"}}}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"lookup","args":{"q":"Paris"}}}]},"finishReason":"STOP"}]}""",
        ).joinToString("\n\n") { "data: $it" } + "\n\n"
        val client = HttpClient(MockEngine {
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = NativeChatTransport(
                client,
                Vault,
                profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"),
            )
            fun userMessage(id: String) = ChatMessage(
                id = id,
                role = ChatRole.USER,
                parts = listOf(ChatPart.Text("Look up Paris")),
                createdAtEpochMillis = 0,
            )

            val first = transport.stream(conversation(), listOf(userMessage("user-1")))
                .toList().filterIsInstance<ChatStreamEvent.ToolCallDelta>()
            val second = transport.stream(conversation(), listOf(userMessage("user-2")))
                .toList().filterIsInstance<ChatStreamEvent.ToolCallDelta>()

            assertEquals(2, first.size)
            assertEquals(listOf("conversation:c:after:user-1:tool-0", "conversation:c:after:user-1:tool-0"), first.map { it.callId })
            assertEquals(listOf("conversation:c:after:user-2:tool-0", "conversation:c:after:user-2:tool-0"), second.map { it.callId })
            assertTrue(first.map { it.callId }.toSet().intersect(second.map { it.callId }.toSet()).isEmpty())
        } finally { client.close() }
    }

    @Test
    fun geminiChatPrefersOAuthBearerOverApiKey() = runTest {
        val sse = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]},\"finishReason\":\"STOP\"}]}\n\n"
        var authorization: String? = null
        var googleKey: String? = null
        val client = HttpClient(MockEngine { request ->
            authorization = request.headers[HttpHeaders.Authorization]
            googleKey = request.headers["x-goog-api-key"]
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        val vault = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = when (credentialName) {
                "apiKey" -> "api-secret"
                me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN -> "oauth-access"
                else -> null
            }
            override fun setSecret(providerId: String, credentialName: String, value: String) = true
            override fun removeSecret(providerId: String, credentialName: String) = true
        }
        try {
            val profile = profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com").copy(
                oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
            )
            NativeChatTransport(client, vault, profile).stream(conversation(), messages()).toList()
            assertEquals("Bearer oauth-access", authorization)
            assertEquals(null, googleKey)
        } finally { client.close() }
    }

    @Test
    fun nativeProtocolsGroupOutOfOrderParallelToolResultsAndPreserveCallIds() = runTest {
        val history = listOf(
            ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("Find two cities")), createdAtEpochMillis = 1),
            ChatMessage(
                role = ChatRole.ASSISTANT,
                parts = listOf(
                    ChatPart.Tool("call-a", "lookup", "{}", output = "Paris"),
                    ChatPart.Tool("call-b", "lookup", "{}", output = "Rome"),
                ),
                createdAtEpochMillis = 2,
            ),
            // Parallel tools may finish in a different order than the assistant declared them.
            ChatMessage(role = ChatRole.TOOL, parts = listOf(ChatPart.Text("Rome")), createdAtEpochMillis = 3, toolCallId = "call-b"),
            ChatMessage(role = ChatRole.TOOL, parts = listOf(ChatPart.Text("Paris")), createdAtEpochMillis = 4, toolCallId = "call-a"),
        )

        for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
            val sse = if (protocol == ProviderProtocol.ANTHROPIC) {
                "data: {\"type\":\"message_stop\"}\n\n"
            } else {
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"done\"}]},\"finishReason\":\"STOP\"}]}\n\n"
            }
            var capturedBody = ""
            val client = HttpClient(MockEngine { request ->
                capturedBody = (request.body as TextContent).text
                respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            })
            try {
                NativeChatTransport(client, Vault, profile(protocol, if (protocol == ProviderProtocol.ANTHROPIC) "https://api.anthropic.test" else "https://generativelanguage.googleapis.com"))
                    .stream(conversation(), history).toList()

                val body = Json.parseToJsonElement(capturedBody).jsonObject
                val turns = if (protocol == ProviderProtocol.ANTHROPIC) body["messages"]!!.jsonArray else body["contents"]!!.jsonArray
                assertEquals(3, turns.size, "$protocol should coalesce adjacent tool outputs into one user turn")
                val callBlocks = if (protocol == ProviderProtocol.ANTHROPIC) {
                    turns[1].jsonObject["content"]!!.jsonArray
                } else turns[1].jsonObject["parts"]!!.jsonArray
                assertEquals(2, callBlocks.size)
                val callIds = callBlocks.map { block ->
                    val obj = if (protocol == ProviderProtocol.ANTHROPIC) block.jsonObject else block.jsonObject["functionCall"]!!.jsonObject
                    obj["id"]!!.jsonPrimitive.content
                }
                assertEquals(listOf("call-a", "call-b"), callIds)
                val callNames = callBlocks.map { block ->
                    val obj = if (protocol == ProviderProtocol.ANTHROPIC) block.jsonObject else block.jsonObject["functionCall"]!!.jsonObject
                    obj["name"]!!.jsonPrimitive.content
                }
                assertEquals(listOf("lookup", "lookup"), callNames)
                val resultBlocks = if (protocol == ProviderProtocol.ANTHROPIC) {
                    turns[2].jsonObject["content"]!!.jsonArray
                } else turns[2].jsonObject["parts"]!!.jsonArray
                assertEquals(2, resultBlocks.size)
                val resultIds = resultBlocks.map { block ->
                    val field = if (protocol == ProviderProtocol.ANTHROPIC) "tool_use_id" else "id"
                    val obj = if (protocol == ProviderProtocol.ANTHROPIC) block.jsonObject else block.jsonObject["functionResponse"]!!.jsonObject
                    obj[field]!!.jsonPrimitive.content
                }
                assertEquals(listOf("call-b", "call-a"), resultIds)
                val resultValues = resultBlocks.map { block ->
                    if (protocol == ProviderProtocol.ANTHROPIC) {
                        block.jsonObject["content"]!!.jsonPrimitive.content
                    } else {
                        block.jsonObject["functionResponse"]!!.jsonObject["response"]!!.jsonObject["result"]!!.jsonPrimitive.content
                    }
                }
                assertEquals(listOf("Rome", "Paris"), resultValues)
            } finally { client.close() }
        }
    }

    @Test
    fun geminiPreservesRejectedToolResultAsStructuredErrorWithoutDuplicatingIt() = runTest {
        val rejected = "{\"error\":\"tool_not_executed\"}"
        val history = listOf(
            ChatMessage(
                role = ChatRole.ASSISTANT,
                parts = listOf(ChatPart.Tool("call-denied", "lookup", "{}", output = rejected)),
                createdAtEpochMillis = 1,
            ),
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text(rejected)),
                createdAtEpochMillis = 2,
                toolCallId = "call-denied",
            ),
        )
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(ByteReadChannel("data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            NativeChatTransport(client, Vault, profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"))
                .stream(conversation(), history).toList()

            val turns = Json.parseToJsonElement(capturedBody).jsonObject["contents"]!!.jsonArray
            val responses = turns.flatMap { it.jsonObject["parts"]?.jsonArray.orEmpty() }
                .mapNotNull { it.jsonObject["functionResponse"]?.jsonObject }
            assertEquals(1, responses.size)
            assertEquals("call-denied", responses.single()["id"]!!.jsonPrimitive.content)
            assertEquals("lookup", responses.single()["name"]!!.jsonPrimitive.content)
            assertEquals("tool_not_executed", responses.single()["response"]!!.jsonObject["error"]!!.jsonPrimitive.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiResolvesRepeatedCallIdsUsingTheMostRecentPriorCallInHistory() = runTest {
        val history = listOf(
            ChatMessage(
                role = ChatRole.ASSISTANT,
                parts = listOf(ChatPart.Tool("turn-local-id", "lookup", "{}", output = "{}")),
                createdAtEpochMillis = 1,
            ),
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text("first result")),
                createdAtEpochMillis = 2,
                toolCallId = "turn-local-id",
            ),
            ChatMessage(
                role = ChatRole.ASSISTANT,
                parts = listOf(ChatPart.Tool("turn-local-id", "summarize", "{}", output = "{}")),
                createdAtEpochMillis = 3,
            ),
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text("second result")),
                createdAtEpochMillis = 4,
                toolCallId = "turn-local-id",
            ),
        )
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(
                ByteReadChannel("data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n".encodeToByteArray()),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            NativeChatTransport(client, Vault, profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"))
                .stream(conversation(), history).toList()

            val turns = Json.parseToJsonElement(capturedBody).jsonObject.getValue("contents").jsonArray
            val responses = turns.flatMap { it.jsonObject["parts"]?.jsonArray.orEmpty() }
                .mapNotNull { it.jsonObject["functionResponse"]?.jsonObject }
            assertEquals(listOf("lookup", "summarize"), responses.map { it.getValue("name").jsonPrimitive.content })
            assertEquals(listOf("first result", "second result"), responses.map {
                it.getValue("response").jsonObject.getValue("result").jsonPrimitive.content
            })
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiPreservesStructuredResultsForEveryOutOfOrderToolResponse() = runTest {
        val history = listOf(
            ChatMessage(
                role = ChatRole.ASSISTANT,
                parts = listOf(
                    ChatPart.Tool("call-city", "lookup_city", "{}", output = "{\"city\":\"Paris\"}"),
                    ChatPart.Tool("call-weather", "lookup_weather", "{}", output = "{\"temperature\":12}"),
                ),
                createdAtEpochMillis = 1,
            ),
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text("{\"temperature\":12}")),
                createdAtEpochMillis = 2,
                toolCallId = "call-weather",
            ),
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text("{\"city\":\"Paris\"}")),
                createdAtEpochMillis = 3,
                toolCallId = "call-city",
            ),
        )
        var capturedBody = ""
        val client = HttpClient(MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(
                ByteReadChannel("data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}\n\n".encodeToByteArray()),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            NativeChatTransport(client, Vault, profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"))
                .stream(conversation(), history).toList()

            val toolResults = Json.parseToJsonElement(capturedBody).jsonObject.getValue("contents").jsonArray
                .flatMap { it.jsonObject["parts"]?.jsonArray.orEmpty() }
                .mapNotNull { it.jsonObject["functionResponse"]?.jsonObject }
            assertEquals(listOf("call-weather", "call-city"), toolResults.map { it.getValue("id").jsonPrimitive.content })
            assertEquals(
                listOf("12", "Paris"),
                toolResults.map { result ->
                    val response = result.getValue("response").jsonObject
                    response["temperature"]?.jsonPrimitive?.content ?: response.getValue("city").jsonPrimitive.content
                },
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun nativeProtocolsDeclareModelBuiltInSearchAlongsideFunctionTools() = runTest {
        for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
            val sse = if (protocol == ProviderProtocol.ANTHROPIC) {
                "data: {\"type\":\"message_stop\"}\n\n"
            } else {
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"done\"}]},\"finishReason\":\"STOP\"}]}\n\n"
            }
            var capturedBody = ""
            val client = HttpClient(MockEngine { request ->
                capturedBody = (request.body as TextContent).text
                respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            })
            try {
                NativeChatTransport(
                    client,
                    Vault,
                    profile(protocol, if (protocol == ProviderProtocol.ANTHROPIC) "https://api.anthropic.test" else "https://generativelanguage.googleapis.com"),
                    tools = listOf(OpenAiToolDefinition("lookup", "Look up", "{\"type\":\"object\"}")),
                    builtInSearchEnabled = true,
                ).stream(conversation(), messages()).toList()

                val body = Json.parseToJsonElement(capturedBody).jsonObject
                if (protocol == ProviderProtocol.ANTHROPIC) {
                    val declaredTools = body["tools"]!!.jsonArray.map { it.jsonObject }
                    assertEquals("lookup", declaredTools[0]["name"]!!.jsonPrimitive.content)
                    assertEquals("web_search_20250305", declaredTools[1]["type"]!!.jsonPrimitive.content)
                    assertEquals("web_search", declaredTools[1]["name"]!!.jsonPrimitive.content)
                } else {
                    val declaredTools = body["tools"]!!.jsonArray.map { it.jsonObject }
                    assertEquals("lookup", declaredTools[0]["functionDeclarations"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
                    assertEquals("googleSearch", declaredTools[1].keys.single())
                    assertEquals(true, body["toolConfig"]!!.jsonObject["includeServerSideToolInvocations"]!!.jsonPrimitive.content.toBoolean())
                }
            } finally { client.close() }
        }
    }

    @Test
    fun invalidToolSchemaFailsBeforeSendingRequestWithoutEchoingSchema() = runTest {
        var requestCount = 0
        val secretSchemaText = "private schema detail"
        val client = HttpClient(MockEngine {
            requestCount++
            respond("unexpected", HttpStatusCode.OK)
        })
        try {
            val error = assertFailsWith<ProviderRequestException> {
                NativeChatTransport(
                    client,
                    Vault,
                    profile(ProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"),
                    tools = listOf(OpenAiToolDefinition("lookup", "Look up", secretSchemaText)),
                ).stream(conversation(), messages()).toList()
            }
            assertEquals(ProviderRequestProblem.INVALID_TOOL_SCHEMA, error.problem)
            assertTrue(error.message.orEmpty().contains("invalid JSON parameters"))
            assertTrue(!error.message.orEmpty().contains(secretSchemaText))
            assertEquals(0, requestCount)
        } finally { client.close() }
    }

    @Test
    fun nonSuccessResponseIncludesOnlyAnAllowlistedErrorCategory() = runTest {
        val client = HttpClient(MockEngine {
            respond(
                """{"error":{"code":"invalid_api_key","message":"raw-secret-value https://private.test/path"}}""",
                HttpStatusCode.Unauthorized,
            )
        })
        try {
            val error = assertFailsWith<ProviderHttpException> {
                NativeChatTransport(client, Vault, profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test")).stream(conversation(), emptyList()).toList()
            }
            assertEquals(401, error.statusCode)
            assertEquals("invalid_api_key", error.safeErrorCode)
            assertEquals("Provider request failed (HTTP 401): invalid_api_key", error.message)
            assertTrue(!error.message.orEmpty().contains("raw-secret-value"))
            assertTrue(!error.message.orEmpty().contains("private.test"))
        } finally { client.close() }
    }

    @Test
    fun nonSuccessResponseRejectsUnknownCodesAndOversizedErrorBodies() = runTest {
        val privateCode = "x".repeat(20)
        val body = """{"error":{"code":"$privateCode","message":"${"private-body".repeat(900)}"}}"""
        val client = HttpClient(MockEngine { respond(body, HttpStatusCode.TooManyRequests) })
        try {
            val error = assertFailsWith<ProviderHttpException> {
                NativeChatTransport(client, Vault, profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test")).stream(conversation(), emptyList()).toList()
            }
            assertEquals(429, error.statusCode)
            assertEquals(null, error.safeErrorCode)
            assertEquals("Provider request failed (HTTP 429)", error.message)
            assertTrue(!error.message.orEmpty().contains("private-body"))
        } finally { client.close() }
    }

    private fun profile(protocol: ProviderProtocol, baseUrl: String) = OpenAiCompatibleProfile("native", "Native", baseUrl, "claude-test", protocol = protocol)
    private fun conversation() = ChatConversation("c", "a", createdAtEpochMillis = 0)
    private fun messages() = listOf(ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("hello")), createdAtEpochMillis = 0))
    private fun completedToolHistory() = listOf(
        ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("Look up Rome")), createdAtEpochMillis = 1),
        ChatMessage(
            role = ChatRole.ASSISTANT,
            parts = listOf(ChatPart.Tool(callId = "call-old", name = "lookup", inputJson = "{\"city\":\"Rome\"}", output = "Found it")),
            createdAtEpochMillis = 2,
        ),
        ChatMessage(
            role = ChatRole.TOOL,
            parts = listOf(ChatPart.Text("Found it")),
            createdAtEpochMillis = 3,
            toolCallId = "call-old",
        ),
    )
    private object Vault : CredentialVault {
        override fun getSecret(providerId: String, credentialName: String) = if (credentialName == "apiKey") "secret" else null
        override fun setSecret(providerId: String, credentialName: String, value: String) = true
        override fun removeSecret(providerId: String, credentialName: String) = true
    }
}
