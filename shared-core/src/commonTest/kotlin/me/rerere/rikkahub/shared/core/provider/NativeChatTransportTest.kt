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
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NativeChatTransportTest {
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
            capturedBody = request.body.toString()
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
    fun nonSuccessResponseExposesOnlyStatus() = runTest {
        val client = HttpClient(MockEngine { respond("secret body", HttpStatusCode.Unauthorized) })
        try {
            val error = assertFailsWith<ProviderHttpException> {
                NativeChatTransport(client, Vault, profile(ProviderProtocol.ANTHROPIC, "https://api.anthropic.test")).stream(conversation(), emptyList()).toList()
            }
            assertEquals(401, error.statusCode)
            assertEquals("Provider request failed (HTTP 401)", error.message)
        } finally { client.close() }
    }

    private fun profile(protocol: ProviderProtocol, baseUrl: String) = OpenAiCompatibleProfile("native", "Native", baseUrl, "claude-test", protocol = protocol)
    private fun conversation() = ChatConversation("c", "a", createdAtEpochMillis = 0)
    private fun messages() = listOf(ChatMessage(role = ChatRole.USER, parts = listOf(ChatPart.Text("hello")), createdAtEpochMillis = 0))
    private object Vault : CredentialVault {
        override fun getSecret(providerId: String, credentialName: String) = if (credentialName == "apiKey") "secret" else null
        override fun setSecret(providerId: String, credentialName: String, value: String) = true
        override fun removeSecret(providerId: String, credentialName: String) = true
    }
}
