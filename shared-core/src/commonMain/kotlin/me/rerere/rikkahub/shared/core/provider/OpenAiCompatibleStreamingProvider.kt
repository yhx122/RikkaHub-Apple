package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.chat.SseEvent
import me.rerere.rikkahub.shared.core.chat.SseParser

/** Stream events emitted by OpenAI-compatible chat completion endpoints. */
sealed interface ChatStreamEvent {
    data class TextDelta(val text: String) : ChatStreamEvent
    data class ReasoningDelta(val text: String) : ChatStreamEvent
    data class ToolCallDelta(
        val index: Int,
        val callId: String?,
        val name: String?,
        val arguments: String,
    ) : ChatStreamEvent
    data class Usage(val usage: ChatUsage) : ChatStreamEvent
    data class Finished(val reason: String?) : ChatStreamEvent
}

/** Provider-neutral chat stream boundary used by the shared generation/session layer. */
fun interface ChatStreamTransport {
    fun stream(conversation: me.rerere.rikkahub.shared.core.chat.ChatConversation, messages: List<ChatMessage>): Flow<ChatStreamEvent>
}

enum class ProviderRequestProblem {
    EMPTY_MODEL,
    UNSUPPORTED_PART,
    INVALID_IMAGE_URI,
    INVALID_DOCUMENT_URI,
    UNSUPPORTED_DOCUMENT_FORMAT,
    INVALID_DOCUMENT_CONTENT,
    INVALID_TOOL_SCHEMA,
    INVALID_TOOL_ARGUMENTS,
    UNFINISHED_TOOL_CALL,
    MISSING_TOOL_CALL_ID,
}

/** Safe, content-free request error. It never includes a key, URL, prompt, or attachment path. */
class ProviderRequestException(
    val problem: ProviderRequestProblem,
    val partType: String? = null,
) : Exception(
    when (problem) {
        ProviderRequestProblem.EMPTY_MODEL -> "A model ID is required"
        ProviderRequestProblem.UNSUPPORTED_PART -> "A message contains an unsupported part${partType?.let { " ($it)" }.orEmpty()}"
        ProviderRequestProblem.INVALID_IMAGE_URI -> "An image must be an HTTP(S) URL or a data URL before it is sent"
        ProviderRequestProblem.INVALID_DOCUMENT_URI -> "A document attachment is unavailable in app storage"
        ProviderRequestProblem.UNSUPPORTED_DOCUMENT_FORMAT -> "This document format cannot be sent as text"
        ProviderRequestProblem.INVALID_DOCUMENT_CONTENT -> "A document attachment is invalid or exceeds the text import limit"
        ProviderRequestProblem.INVALID_TOOL_SCHEMA -> "A tool definition contains invalid JSON parameters"
        ProviderRequestProblem.INVALID_TOOL_ARGUMENTS -> "A completed tool call contains invalid JSON arguments"
        ProviderRequestProblem.UNFINISHED_TOOL_CALL -> "A message contains a tool call without a completed result"
        ProviderRequestProblem.MISSING_TOOL_CALL_ID -> "A tool result is missing its call ID"
    }
)

class ProviderHttpException(
    val statusCode: Int,
    /** Optional allowlisted provider error category; arbitrary response text is never exposed. */
    val safeErrorCode: String? = null,
) : Exception(
    "Provider request failed (HTTP $statusCode)" + safeErrorCode?.let { ": $it" }.orEmpty(),
)

private const val MAX_PROVIDER_ERROR_BODY_CHARS = 8_192
private val SAFE_PROVIDER_ERROR_CODES = setOf(
    "invalid_request_error",
    "authentication_error",
    "permission_error",
    "rate_limit_error",
    "server_error",
    "model_not_found",
    "invalid_api_key",
    "insufficient_quota",
    "context_length_exceeded",
    "unsupported_parameter",
    "not_found_error",
    "overloaded_error",
)

/** Extracts only a known provider category from a bounded JSON prefix, never arbitrary body text. */
internal fun safeProviderErrorCode(body: String): String? {
    if (body.length > MAX_PROVIDER_ERROR_BODY_CHARS) return null
    val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
    val error = root["error"] as? JsonObject
    val candidate = listOfNotNull(
        (error?.get("code") as? JsonPrimitive)?.contentOrNull,
        (error?.get("type") as? JsonPrimitive)?.contentOrNull,
        (root["code"] as? JsonPrimitive)?.contentOrNull,
    ).firstOrNull { it in SAFE_PROVIDER_ERROR_CODES }
    return candidate
}

internal suspend fun io.ktor.client.statement.HttpResponse.safeProviderErrorCode(): String? {
    val bytes = ByteArray(MAX_PROVIDER_ERROR_BODY_CHARS + 1)
    val channel = bodyAsChannel()
    var count = 0
    while (count < bytes.size) {
        val read = channel.readAvailable(bytes, count, bytes.size - count)
        if (read <= 0) break
        count += read
    }
    if (count > MAX_PROVIDER_ERROR_BODY_CHARS) return null
    return safeProviderErrorCode(bytes.decodeToString(0, count))
}

class ProviderStreamException : Exception("Provider returned an invalid streaming response")

data class OpenAiToolDefinition(
    val name: String,
    val description: String,
    /** JSON object text, validated before it is sent. */
    val parametersJson: String,
)

internal fun OpenAiToolDefinition.parametersObject(json: Json): JsonObject =
    runCatching { json.parseToJsonElement(parametersJson).jsonObject }
        .getOrElse { throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_SCHEMA) }

data class OpenAiCompatibleRequest(
    val baseUrl: String,
    val apiKey: String?,
    val model: String,
    val messages: List<ChatMessage>,
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val temperature: Double? = null,
    val maxTokens: Int? = null,
    val includeHistoryReasoning: Boolean = true,
    val includeUsage: Boolean = false,
    val tools: List<OpenAiToolDefinition> = emptyList(),
    val toolChoice: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val topP: Double? = null,
    val customBody: JsonObject = JsonObject(emptyMap()),
)

/**
 * OpenAI Chat Completions transport shared by OpenAI-compatible providers such as DeepSeek and
 * local compatible servers. Credentials are passed per request and are never included in error
 * text. The caller supplies a platform-configured Ktor client; TLS verification remains enabled.
 *
 * File URLs must be materialized by the Apple file adapter before calling this provider. This
 * transport accepts remote and data URLs for images and reports other attachment kinds explicitly.
 */
class OpenAiCompatibleStreamingProvider(
    private val client: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val imageResolver: LocalImageResolver? = null,
    private val documentResolver: LocalDocumentResolver? = null,
) {
    fun stream(request: OpenAiCompatibleRequest): Flow<ChatStreamEvent> = channelFlow {
        if (request.model.isBlank()) throw ProviderRequestException(ProviderRequestProblem.EMPTY_MODEL)
        require(request.baseUrl.startsWith("https://") || request.baseUrl.startsWith("http://")) {
            "Base URL must use HTTP or HTTPS"
        }
        val body = encodeRequestBody(request)

        client.preparePost(request.endpointUrl()) {
            contentType(ContentType.Application.Json)
            openAiRequestHeaders(request).forEach { (name, value) -> header(name, value) }
            setBody(json.encodeToString(JsonObject.serializer(), body))
            timeout { requestTimeoutMillis = 120_000 }
        }.execute { response ->
            if (response.status.value !in 200..299) {
                throw ProviderHttpException(response.status.value, response.safeProviderErrorCode())
            }
            val parser = SseParser()
            val channel = response.bodyAsChannel()
            var finished = false
            while (true) {
                val line = channel.readUTF8Line() ?: break
                parser.acceptLine(line)?.let { event ->
                    if (event.data == "[DONE]") {
                        if (!finished) send(ChatStreamEvent.Finished(null))
                        return@execute
                    }
                    decodeEvents(event).forEach {
                        if (it is ChatStreamEvent.Finished) finished = true
                        send(it)
                    }
                }
            }
            parser.finish()?.let { event ->
                if (event.data == "[DONE]") {
                    if (!finished) send(ChatStreamEvent.Finished(null))
                } else {
                    decodeEvents(event).forEach {
                        if (it is ChatStreamEvent.Finished) finished = true
                        send(it)
                    }
                }
            }
        }
    }.buffer(0) // Preserve backpressure while sending from the Ktor response context.

    internal fun encodeRequestBody(request: OpenAiCompatibleRequest): JsonObject {
        val generated = buildJsonObject {
        put("model", request.model)
        put("stream", true)
        if (request.reasoningLevel != ReasoningLevel.AUTO) {
            put("reasoning_effort", request.reasoningLevel.effort)
        }
        // Android's OpenAI provider omits stream_options for Mistral, whose
        // Chat Completions endpoint rejects that field.
        if (request.includeUsage && Url(request.baseUrl).host.lowercase() != "api.mistral.ai") {
            put("stream_options", buildJsonObject { put("include_usage", true) })
        }
        request.temperature?.let { put("temperature", it) }
        request.topP?.let { put("top_p", it) }
        request.maxTokens?.let { put("max_tokens", it) }
        if (request.tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                request.tools.forEach { tool ->
                    val parameters = tool.parametersObject(json)
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", parameters)
                        })
                    })
                }
            })
            request.toolChoice?.let { put("tool_choice", it) }
        }
        // Apple sessions keep the tool output on the assistant part for UI/history and also
        // append a ChatRole.TOOL message for providers that require an explicit result turn.
        // Prefer that explicit turn when present; only synthesize results for imported histories
        // that contain the embedded assistant part alone.
        val explicitToolResultIds = request.messages.asSequence()
            .filter { it.role == ChatRole.TOOL }
            .mapNotNull { it.toolCallId?.takeIf(String::isNotBlank) }
            .toSet()
        put("messages", buildJsonArray {
            request.messages.forEach { message ->
                if (message.role == ChatRole.ASSISTANT) {
                    addAssistantMessages(message, request.includeHistoryReasoning, explicitToolResultIds)
                } else {
                    addNonAssistantMessage(message)
                }
            }
        })
        }
        return mergeCustomRequestBody(generated, request.customBody)
    }

    private fun kotlinx.serialization.json.JsonArrayBuilder.addNonAssistantMessage(message: ChatMessage) {
        val contentParts = message.parts.mapNotNull { part ->
            when (part) {
                is ChatPart.Text -> textPart(part.text)
                is ChatPart.Image -> imagePart(part.uri, part.mimeType)
                is ChatPart.Reasoning -> null
                is ChatPart.Tool -> throw ProviderRequestException(
                    ProviderRequestProblem.UNSUPPORTED_PART,
                    "tool",
                )
                is ChatPart.Document -> textPart(resolveDocumentPrompt(part, documentResolver))
                is ChatPart.Audio -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "audio")
                is ChatPart.Video -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "video")
            }
        }
        if (message.role == ChatRole.TOOL && message.toolCallId.isNullOrBlank()) {
            throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID)
        }
        if (contentParts.isEmpty() && message.role != ChatRole.TOOL) return
        add(buildJsonObject {
            put("role", message.role.wireValue)
            if (message.role == ChatRole.TOOL) put("tool_call_id", message.toolCallId.orEmpty())
            if (contentParts.size == 1 && contentParts.single()["type"]?.jsonPrimitive?.contentOrNull == "text") {
                put("content", contentParts.single()["text"] ?: JsonPrimitive(""))
            } else {
                put("content", contentParts.asContent())
            }
        })
    }

    private fun kotlinx.serialization.json.JsonArrayBuilder.addAssistantMessages(
        message: ChatMessage,
        includeReasoning: Boolean,
        explicitToolResultIds: Set<String>,
    ) {
        val contentParts = mutableListOf<kotlinx.serialization.json.JsonObject>()
        var reasoning: String? = null
        val tools = mutableListOf<ChatPart.Tool>()

        fun flushGroup() {
            val usableReasoning = reasoning?.takeIf { includeReasoning && it.isNotBlank() }
            if (contentParts.isEmpty() && usableReasoning == null && tools.isEmpty()) return
            add(buildJsonObject {
                put("role", "assistant")
                if (usableReasoning != null) put("reasoning_content", usableReasoning)
                if (contentParts.isEmpty()) {
                    put("content", "")
                } else if (contentParts.size == 1 && contentParts.single()["type"]?.jsonPrimitive?.contentOrNull == "text" &&
                    usableReasoning == null && tools.isEmpty()) {
                    put("content", contentParts.single()["text"] ?: JsonPrimitive(""))
                } else {
                    put("content", contentParts.asContent())
                }
                if (tools.isNotEmpty()) {
                    put("tool_calls", buildJsonArray {
                        tools.forEach { tool ->
                            if (tool.callId.isBlank()) {
                                throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID)
                            }
                            if (tool.output == null) {
                                throw ProviderRequestException(ProviderRequestProblem.UNFINISHED_TOOL_CALL)
                            }
                            val arguments = runCatching { json.parseToJsonElement(tool.inputJson).jsonObject.toString() }
                                .getOrElse { throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_ARGUMENTS) }
                            add(buildJsonObject {
                                put("id", tool.callId)
                                put("type", "function")
                                put("function", buildJsonObject {
                                    put("name", tool.name)
                                    put("arguments", arguments)
                                })
                            })
                        }
                    })
                }
            })
            tools.forEach { tool ->
                if (tool.callId !in explicitToolResultIds) {
                    add(buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", tool.callId)
                        put("content", tool.output.orEmpty())
                    })
                }
            }
            contentParts.clear()
            tools.clear()
            reasoning = null
        }

        message.parts.forEach { part ->
            when (part) {
                is ChatPart.Text -> {
                    if (tools.isNotEmpty()) flushGroup()
                    contentParts += textPart(part.text)
                }
                is ChatPart.Image -> {
                    if (tools.isNotEmpty()) flushGroup()
                    contentParts += imagePart(part.uri, part.mimeType)
                }
                is ChatPart.Reasoning -> {
                    if (tools.isNotEmpty()) flushGroup()
                    reasoning = part.text
                }
                is ChatPart.Tool -> {
                    if (part.output == null) {
                        throw ProviderRequestException(ProviderRequestProblem.UNFINISHED_TOOL_CALL)
                    }
                    tools += part
                }
                is ChatPart.Document -> contentParts += textPart(resolveDocumentPrompt(part, documentResolver))
                is ChatPart.Audio -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "audio")
                is ChatPart.Video -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "video")
            }
        }
        flushGroup()
    }

    private fun List<kotlinx.serialization.json.JsonObject>.asContent() = buildJsonArray {
        forEach { add(it) }
    }

    private fun textPart(text: String) = buildJsonObject {
        put("type", "text")
        put("text", text)
    }

    private fun imagePart(uri: String, mimeType: String?) = buildJsonObject {
        put("type", "image_url")
        put("image_url", buildJsonObject { put("url", resolveImageDataUrl(uri, mimeType, imageResolver)) })
    }

    private fun decodeEvents(event: SseEvent): List<ChatStreamEvent> {
        val root = runCatching { json.parseToJsonElement(event.data).jsonObject }.getOrNull()
            ?: throw ProviderStreamException()
        root["error"]?.let { throw ProviderStreamException() }
        val usageEvent = (root["usage"] as? JsonObject)?.let { usage ->
            val promptTokens = usage.intOrZero("prompt_tokens")
            val completionTokens = usage.intOrZero("completion_tokens")
            val totalTokens = usage["total_tokens"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: promptTokens + completionTokens
            if (usage.isNotEmpty()) {
                ChatStreamEvent.Usage(
                    ChatUsage(
                        promptTokens = promptTokens,
                        completionTokens = completionTokens,
                        cachedTokens = (usage["prompt_tokens_details"] as? JsonObject)?.intOrZero("cached_tokens") ?: 0,
                        totalTokens = totalTokens,
                    )
                )
            } else null
        }

        val events = mutableListOf<ChatStreamEvent>()
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
        if (choice == null) {
            usageEvent?.let(events::add)
            return events
        }

        val delta = choice["delta"]?.jsonObject
        if (delta != null) {
            delta.string("content")?.takeIf(String::isNotEmpty)?.let { events += ChatStreamEvent.TextDelta(it) }
            (delta.string("reasoning_content") ?: delta.string("reasoning"))
                ?.takeIf(String::isNotEmpty)?.let { events += ChatStreamEvent.ReasoningDelta(it) }
            delta["tool_calls"]?.jsonArray?.forEach { rawTool ->
                val tool = rawTool.jsonObject
                val function = tool["function"]?.jsonObject
                events += ChatStreamEvent.ToolCallDelta(
                    index = tool["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                    callId = tool.string("id"),
                    name = function?.string("name"),
                    arguments = function?.string("arguments").orEmpty(),
                )
            }
        }
        choice.string("finish_reason")?.let { events += ChatStreamEvent.Finished(it) }
        usageEvent?.let(events::add)
        return events
    }

    private fun JsonObject.string(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.intOrZero(name: String): Int =
        this[name]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

    private val ChatRole.wireValue: String
        get() = when (this) {
            ChatRole.SYSTEM -> "system"
            ChatRole.USER -> "user"
            ChatRole.ASSISTANT -> "assistant"
            ChatRole.TOOL -> "tool"
        }
}

/** Custom profile/assistant headers override generated authentication case-insensitively. */
internal fun openAiRequestHeaders(request: OpenAiCompatibleRequest): List<Pair<String, String>> = mergeRequestHeaders(
    request.apiKey?.takeIf(String::isNotBlank)?.let { listOf(HttpHeaders.Authorization to "Bearer $it") }.orEmpty(),
    request.headers.entries.map { it.key to it.value },
)

internal fun mergeCustomRequestBody(base: JsonObject, custom: JsonObject): JsonObject =
    custom.entries.fold(base) { merged, (key, value) ->
        val existing = merged[key]
        val result = if (existing is JsonObject && value is JsonObject) {
            mergeCustomRequestBody(existing, value)
        } else value
        JsonObject(merged + (key to result))
    }

/** Adapter that leaves provider/model settings and prompt assembly outside the wire transport. */
class OpenAiCompatibleChatTransport(
    private val provider: OpenAiCompatibleStreamingProvider,
    private val createRequest: (
        me.rerere.rikkahub.shared.core.chat.ChatConversation,
        List<ChatMessage>,
    ) -> OpenAiCompatibleRequest,
) : ChatStreamTransport {
    override fun stream(
        conversation: me.rerere.rikkahub.shared.core.chat.ChatConversation,
        messages: List<ChatMessage>,
    ): Flow<ChatStreamEvent> = provider.stream(createRequest(conversation, messages))
}

private fun OpenAiCompatibleRequest.endpointUrl(): String {
    val base = baseUrl.trimEnd('/')
    return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
}
