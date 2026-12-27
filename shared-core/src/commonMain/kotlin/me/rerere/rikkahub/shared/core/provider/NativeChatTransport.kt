package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Anthropic Messages and Gemini generateContent SSE adapter for profiles using native APIs. */
class NativeChatTransport(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val profile: OpenAiCompatibleProfile,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ChatStreamTransport {
    override fun stream(conversation: ChatConversation, messages: List<ChatMessage>): Flow<ChatStreamEvent> = channelFlow {
        require(profile.protocol != ProviderProtocol.OPENAI) { "Native transport requires Anthropic or Gemini protocol" }
        if (profile.modelId.isBlank()) throw ProviderRequestException(ProviderRequestProblem.EMPTY_MODEL)
        val key = vault.getSecret(profile.id, OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL)
        val base = profile.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://")) { "Base URL must use HTTP or HTTPS" }
        val anthropic = profile.protocol == ProviderProtocol.ANTHROPIC
        val endpoint = if (anthropic) {
            when {
                base.endsWith("/messages") -> base
                base.endsWith("/v1") -> "$base/messages"
                else -> "$base/v1/messages"
            }
        } else {
            val endpointBase = if (base.endsWith("/v1beta")) base else "$base/v1beta"
            val model = profile.modelId.removePrefix("models/")
            require(model.isNotBlank() && model.all { it.isLetterOrDigit() || it in "._-" }) { "Gemini model ID is invalid" }
            "$endpointBase/models/$model:streamGenerateContent?alt=sse"
        }
        val body = if (anthropic) anthropicBody(messages) else geminiBody(messages)
        client.preparePost(endpoint) {
            contentType(ContentType.Application.Json)
            if (anthropic) {
                key?.takeIf(String::isNotBlank)?.let { header("x-api-key", it) }
                header("anthropic-version", "2023-06-01")
            } else {
                key?.takeIf(String::isNotBlank)?.let { header("x-goog-api-key", it) }
            }
            profile.customHeaderNames.forEach { name ->
                vault.getSecret(profile.id, "header:$name")?.let { value -> header(name, value) }
            }
            setBody(json.encodeToString(JsonObject.serializer(), body))
            timeout { requestTimeoutMillis = 120_000 }
        }.execute { response ->
            if (response.status.value !in 200..299) throw ProviderHttpException(response.status.value)
            val parser = me.rerere.rikkahub.shared.core.chat.SseParser()
            val channel = response.bodyAsChannel()
            var finished = false
            var inputTokens = 0
            var outputTokens = 0
            var cachedInputTokens = 0
            suspend fun decode(data: String, eventName: String? = null) {
                if (data == "[DONE]") {
                    if (!finished) send(ChatStreamEvent.Finished(null))
                    finished = true
                    return
                }
                val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: throw ProviderStreamException()
                root["error"]?.let { throw ProviderStreamException() }
                if (anthropic) {
                    when (eventName ?: root.str("type")) {
                        "content_block_delta" -> {
                            val delta = root["delta"]?.jsonObject ?: return
                            when (delta.str("type")) {
                                "text_delta" -> delta.str("text")?.takeIf(String::isNotEmpty)?.let { send(ChatStreamEvent.TextDelta(it)) }
                                "thinking_delta" -> delta.str("thinking")?.takeIf(String::isNotEmpty)?.let { send(ChatStreamEvent.ReasoningDelta(it)) }
                            }
                        }
                        "message_start" -> root["message"]?.jsonObject?.get("usage")?.jsonObject?.let { usage ->
                            inputTokens = usage.num("input_tokens")
                            cachedInputTokens = usage.num("cache_creation_input_tokens") + usage.num("cache_read_input_tokens")
                        }
                        "message_delta" -> {
                            root["usage"]?.jsonObject?.let { usage ->
                                outputTokens = usage.num("output_tokens")
                                send(ChatStreamEvent.Usage(ChatUsage(
                                    promptTokens = inputTokens,
                                    completionTokens = outputTokens,
                                    cachedTokens = cachedInputTokens,
                                )))
                            }
                            root["delta"]?.jsonObject?.str("stop_reason")?.let { send(ChatStreamEvent.Finished(it)); finished = true }
                        }
                        "message_stop" -> if (!finished) { send(ChatStreamEvent.Finished(null)); finished = true }
                    }
                } else {
                    root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.let { candidate ->
                        candidate["content"]?.jsonObject?.get("parts")?.jsonArray?.forEach { raw ->
                            val part = raw.jsonObject
                            part.str("text")?.takeIf(String::isNotEmpty)?.let { text ->
                                if (part["thought"]?.jsonPrimitive?.contentOrNull == "true") {
                                    send(ChatStreamEvent.ReasoningDelta(text))
                                } else {
                                    send(ChatStreamEvent.TextDelta(text))
                                }
                            }
                        }
                        candidate.str("finishReason")?.let { send(ChatStreamEvent.Finished(it)); finished = true }
                    }
                    root["usageMetadata"]?.jsonObject?.let { usage ->
                        send(ChatStreamEvent.Usage(ChatUsage(
                            promptTokens = usage.num("promptTokenCount"),
                            completionTokens = usage.num("candidatesTokenCount"),
                            cachedTokens = usage.num("cachedContentTokenCount"),
                            totalTokens = usage.num("totalTokenCount"),
                        )))
                    }
                }
            }
            var eventName: String? = null
            while (true) {
                val line = channel.readUTF8Line() ?: break
                if (line.startsWith("event:")) eventName = line.substringAfter(':').trim()
                parser.acceptLine(line)?.let { event -> decode(event.data, eventName); eventName = null }
            }
            parser.finish()?.let { decode(it.data, eventName) }
            if (!finished) throw ProviderStreamException()
        }
    }.buffer(0)

    private fun anthropicBody(messages: List<ChatMessage>) = buildJsonObject {
        put("model", profile.modelId)
        put("max_tokens", 4096)
        put("stream", true)
        val system = messages.filter { it.role == ChatRole.SYSTEM }.flatMap { it.parts }.filterIsInstance<ChatPart.Text>().joinToString("\n") { it.text }
        if (system.isNotBlank()) put("system", system)
        put("messages", buildJsonArray {
                messages.filter { it.role != ChatRole.SYSTEM }.forEach { message ->
                    if (message.role == ChatRole.TOOL) throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "tool")
                val role = if (message.role == ChatRole.ASSISTANT) "assistant" else "user"
                add(buildJsonObject {
                    put("role", role)
                    put("content", buildJsonArray {
                        message.parts.forEach { part -> when (part) {
                            is ChatPart.Text -> add(buildJsonObject { put("type", "text"); put("text", part.text) })
                            is ChatPart.Image -> add(anthropicImage(part.uri))
                            is ChatPart.Reasoning -> Unit
                            else -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, part::class.simpleName)
                        } }
                    })
                })
            }
        })
    }

    private fun geminiBody(messages: List<ChatMessage>) = buildJsonObject {
        val system = messages.filter { it.role == ChatRole.SYSTEM }.flatMap { it.parts }.filterIsInstance<ChatPart.Text>().joinToString("\n") { it.text }
        if (system.isNotBlank()) put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
        put("contents", buildJsonArray {
                messages.filter { it.role != ChatRole.SYSTEM }.forEach { message ->
                    if (message.role == ChatRole.TOOL) throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "tool")
                add(buildJsonObject {
                    put("role", if (message.role == ChatRole.ASSISTANT) "model" else "user")
                    put("parts", buildJsonArray {
                        message.parts.forEach { part -> when (part) {
                            is ChatPart.Text -> add(buildJsonObject { put("text", part.text) })
                            is ChatPart.Image -> add(geminiImage(part.uri))
                            is ChatPart.Reasoning -> Unit
                            else -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, part::class.simpleName)
                        } }
                    })
                })
            }
        })
        put("generationConfig", buildJsonObject { put("responseMimeType", "text/plain") })
    }

    private fun anthropicImage(uri: String) = buildJsonObject {
        put("type", "image")
        if (uri.startsWith("data:")) {
            val mime = uri.substringAfter("data:").substringBefore(';')
            val data = uri.substringAfter(",", "")
            if (mime.isBlank() || data.isBlank()) throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
            put("source", buildJsonObject { put("type", "base64"); put("media_type", mime); put("data", data) })
        } else if (uri.startsWith("https://") || uri.startsWith("http://")) {
            put("source", buildJsonObject { put("type", "url"); put("url", uri) })
        } else throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
    }

    private fun geminiImage(uri: String) = buildJsonObject {
        if (!uri.startsWith("data:")) throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "remote image")
        val mime = uri.substringAfter("data:").substringBefore(';')
        val data = uri.substringAfter(',', "")
        if (mime.isBlank() || data.isBlank()) throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
        put("inlineData", buildJsonObject { put("mimeType", mime); put("data", data) })
    }

    private fun JsonObject.str(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.num(name: String): Int = this[name]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
}
