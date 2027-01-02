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
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthAccessTokenResolver

/** Anthropic Messages and Gemini generateContent SSE adapter for profiles using native APIs. */
class NativeChatTransport(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val profile: OpenAiCompatibleProfile,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val tools: List<OpenAiToolDefinition> = emptyList(),
    private val imageResolver: LocalImageResolver? = null,
    private val documentResolver: LocalDocumentResolver? = null,
    private val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    private val builtInSearchEnabled: Boolean = false,
    private val temperature: Double? = null,
    private val topP: Double? = null,
    private val maxTokens: Int? = null,
    private val oauthAccessToken: String? = null,
    private val additionalHeaders: List<Pair<String, String>> = emptyList(),
    private val customBody: JsonObject = JsonObject(emptyMap()),
) : ChatStreamTransport {
    private val oauthTokens = OAuthAccessTokenResolver(client, vault)

    override fun stream(conversation: ChatConversation, messages: List<ChatMessage>): Flow<ChatStreamEvent> = channelFlow {
        require(profile.protocol != ProviderProtocol.OPENAI) { "Native transport requires Anthropic or Gemini protocol" }
        if (profile.modelId.isBlank()) throw ProviderRequestException(ProviderRequestProblem.EMPTY_MODEL)
        val key = vault.getSecret(profile.id, OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL)
        val bearerToken = oauthAccessToken ?: if (profile.oauth != null) {
            oauthTokens.resolve(profile.id, profile.oauth)
        } else null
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
        val generatedBody = if (anthropic) anthropicBody(messages) else geminiBody(messages)
        val body = mergeCustomRequestBody(generatedBody, customBody)
        val resolvedHeaders = mergeRequestHeaders(
            additionalHeaders,
            profile.customHeaderNames.mapNotNull { name ->
                vault.getSecret(profile.id, "header:$name")?.let { name to it }
            },
        )
        client.preparePost(endpoint) {
            contentType(ContentType.Application.Json)
            if (anthropic) {
                if (bearerToken != null) header(HttpHeaders.Authorization, "Bearer $bearerToken")
                else key?.takeIf(String::isNotBlank)?.let { header("x-api-key", it) }
                header("anthropic-version", "2023-06-01")
            } else {
                if (bearerToken != null) header(HttpHeaders.Authorization, "Bearer $bearerToken")
                else key?.takeIf(String::isNotBlank)?.let { header("x-goog-api-key", it) }
            }
            resolvedHeaders.forEach { (name, value) -> header(name, value) }
            setBody(json.encodeToString(JsonObject.serializer(), body))
            timeout { requestTimeoutMillis = 120_000 }
        }.execute { response ->
            if (response.status.value !in 200..299) {
                throw ProviderHttpException(response.status.value, response.safeProviderErrorCode())
            }
            val parser = me.rerere.rikkahub.shared.core.chat.SseParser()
            val channel = response.bodyAsChannel()
            var finished = false
            var inputTokens = 0
            var outputTokens = 0
            var cachedInputTokens = 0
            val anthropicToolIndices = mutableSetOf<Int>()
            val anthropicToolArgumentIndices = mutableSetOf<Int>()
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
                                "input_json_delta" -> delta.str("partial_json")?.takeIf(String::isNotEmpty)?.let {
                                    val index = root.num("index")
                                    if (index !in anthropicToolIndices) throw ProviderStreamException()
                                    anthropicToolArgumentIndices += index
                                    send(ChatStreamEvent.ToolCallDelta(index = index, callId = null, name = null, arguments = it))
                                }
                            }
                        }
                        "content_block_start" -> root["content_block"]?.jsonObject?.let { block ->
                            if (block.str("type") == "tool_use") {
                                val index = root.num("index")
                                val callId = block.str("id")?.takeIf(String::isNotBlank) ?: throw ProviderStreamException()
                                val name = block.str("name")?.takeIf(String::isNotBlank) ?: throw ProviderStreamException()
                                anthropicToolIndices += index
                                send(ChatStreamEvent.ToolCallDelta(
                                    index = index,
                                    callId = callId,
                                    name = name,
                                    arguments = "",
                                ))
                            }
                        }
                        "content_block_stop" -> {
                            val index = root.num("index")
                            if (index in anthropicToolIndices && index !in anthropicToolArgumentIndices) {
                                send(ChatStreamEvent.ToolCallDelta(index = index, callId = null, name = null, arguments = "{}"))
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
                        candidate["content"]?.jsonObject?.get("parts")?.jsonArray?.forEachIndexed { index, raw ->
                            val part = raw.jsonObject
                            part.str("text")?.takeIf(String::isNotEmpty)?.let { text ->
                                if (part["thought"]?.jsonPrimitive?.contentOrNull == "true") {
                                    send(ChatStreamEvent.ReasoningDelta(text))
                                } else {
                                    send(ChatStreamEvent.TextDelta(text))
                                }
                            }
                            part["functionCall"]?.jsonObject?.let { function ->
                                val name = function.str("name")
                                if (name.isNullOrBlank()) throw ProviderStreamException()
                                val arguments = function["args"]?.let { args ->
                                    runCatching { args.jsonObject.toString() }.getOrElse { throw ProviderStreamException() }
                                } ?: "{}"
                                send(ChatStreamEvent.ToolCallDelta(
                                    index = index,
                                    // Gemini permits functionCall.id to be omitted. Keep the ID
                                    // stable for repeated chunks at this part index, and scope the
                                    // fallback to this request when responseId is absent.
                                    callId = function.str("id")?.takeIf(String::isNotBlank)
                                        ?: "${root.str("responseId")?.takeIf(String::isNotBlank)
                                            ?: "conversation:${conversation.id}:after:${messages.lastOrNull()?.id ?: "empty"}"}:tool-$index",
                                    name = name,
                                    arguments = arguments,
                                ))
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
        put("max_tokens", maxTokens?.takeIf { it > 0 } ?: 4096)
        temperature?.let { put("temperature", it) }
        topP?.let { put("top_p", it) }
        put("stream", true)
        when (reasoningLevel) {
            ReasoningLevel.AUTO -> Unit
            ReasoningLevel.OFF -> put("thinking", buildJsonObject { put("type", "disabled") })
            else -> {
                put("thinking", buildJsonObject { put("type", "adaptive"); put("display", "summarized") })
                put("output_config", buildJsonObject { put("effort", reasoningLevel.effort) })
            }
        }
        if (tools.isNotEmpty() || builtInSearchEnabled) {
            put("tools", buildJsonArray {
                tools.forEach { tool -> add(buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("input_schema", tool.parametersObject(json))
                }) }
                if (builtInSearchEnabled) {
                    add(buildJsonObject {
                        put("type", "web_search_20250305")
                        put("name", "web_search")
                    })
                }
            })
        }
        val system = messages.filter { it.role == ChatRole.SYSTEM }.flatMap { it.parts }.mapNotNull { part ->
            when (part) {
                is ChatPart.Text -> part.text
                is ChatPart.Document -> resolveDocumentPrompt(part, documentResolver)
                else -> null
            }
        }.joinToString("\n")
        if (system.isNotBlank()) put("system", system)
        put("messages", buildJsonArray {
            val conversationMessages = messages.filter { it.role != ChatRole.SYSTEM }
            var messageIndex = 0
            while (messageIndex < conversationMessages.size) {
                val message = conversationMessages[messageIndex]
                if (message.role == ChatRole.TOOL) {
                    val toolResults = mutableListOf<ChatMessage>()
                    while (messageIndex < conversationMessages.size && conversationMessages[messageIndex].role == ChatRole.TOOL) {
                        toolResults += conversationMessages[messageIndex++]
                    }
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray { toolResults.forEach { add(anthropicToolResult(it)) } })
                    })
                    continue
                }
                val role = if (message.role == ChatRole.ASSISTANT) "assistant" else "user"
                add(buildJsonObject {
                    put("role", role)
                    put("content", buildJsonArray {
                        message.parts.forEach { part -> when (part) {
                            is ChatPart.Text -> add(buildJsonObject { put("type", "text"); put("text", part.text) })
                            is ChatPart.Image -> add(anthropicImage(part.uri, part.mimeType))
                            is ChatPart.Document -> add(buildJsonObject {
                                put("type", "text")
                                put("text", resolveDocumentPrompt(part, documentResolver))
                            })
                            is ChatPart.Reasoning -> Unit
                            is ChatPart.Tool -> add(anthropicToolUse(part))
                            else -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, part::class.simpleName)
                        }
                        }
                    })
                })
                messageIndex++
            }
        })
    }

    private fun geminiBody(messages: List<ChatMessage>) = buildJsonObject {
        // Resolve function responses against calls already encountered in transcript order.
        // Gemini call IDs can be scoped to one model turn; pre-indexing the whole history lets
        // a later reuse of an ID overwrite the name needed by an earlier response.
        val toolNames = mutableMapOf<String, String>()
        val system = messages.filter { it.role == ChatRole.SYSTEM }.flatMap { it.parts }.mapNotNull { part ->
            when (part) {
                is ChatPart.Text -> part.text
                is ChatPart.Document -> resolveDocumentPrompt(part, documentResolver)
                else -> null
            }
        }.joinToString("\n")
        if (system.isNotBlank()) put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
        put("contents", buildJsonArray {
            val conversationMessages = messages.filter { it.role != ChatRole.SYSTEM }
            var messageIndex = 0
            while (messageIndex < conversationMessages.size) {
                val message = conversationMessages[messageIndex]
                if (message.role == ChatRole.TOOL) {
                    val toolResults = mutableListOf<ChatMessage>()
                    while (messageIndex < conversationMessages.size && conversationMessages[messageIndex].role == ChatRole.TOOL) {
                        toolResults += conversationMessages[messageIndex++]
                    }
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray { toolResults.forEach { add(geminiToolResult(it, toolNames)) } })
                    })
                    continue
                }
                if (message.role == ChatRole.ASSISTANT) {
                    message.parts.filterIsInstance<ChatPart.Tool>().forEach { tool ->
                        if (tool.callId.isNotBlank()) toolNames[tool.callId] = tool.name
                    }
                }
                add(buildJsonObject {
                    put("role", if (message.role == ChatRole.ASSISTANT) "model" else "user")
                    put("parts", buildJsonArray {
                        message.parts.forEach { part -> when (part) {
                            is ChatPart.Text -> add(buildJsonObject { put("text", part.text) })
                            is ChatPart.Image -> add(geminiImage(part.uri, part.mimeType))
                            is ChatPart.Document -> add(buildJsonObject {
                                put("text", resolveDocumentPrompt(part, documentResolver))
                            })
                            is ChatPart.Reasoning -> Unit
                            is ChatPart.Tool -> add(geminiToolUse(part))
                            else -> throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, part::class.simpleName)
                        }
                        }
                    })
                })
                messageIndex++
            }
        })
        if (tools.isNotEmpty() || builtInSearchEnabled) {
            put("tools", buildJsonArray {
                if (tools.isNotEmpty()) add(buildJsonObject {
                    put("functionDeclarations", buildJsonArray {
                        tools.forEach { tool -> add(buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", tool.parametersObject(json))
                        }) }
                    })
                })
                if (builtInSearchEnabled) add(buildJsonObject { put("googleSearch", buildJsonObject {}) })
            })
            if (tools.isNotEmpty() && builtInSearchEnabled) {
                put("toolConfig", buildJsonObject {
                    put("includeServerSideToolInvocations", true)
                })
            }
        }
        if ((tools.isEmpty() && !builtInSearchEnabled) || reasoningLevel != ReasoningLevel.AUTO ||
            temperature != null || topP != null || maxTokens != null
        ) {
            put("generationConfig", buildJsonObject {
                if (tools.isEmpty() && !builtInSearchEnabled) put("responseMimeType", "text/plain")
                temperature?.let { put("temperature", it) }
                topP?.let { put("topP", it) }
                maxTokens?.takeIf { it > 0 }?.let { put("maxOutputTokens", it) }
                if (reasoningLevel != ReasoningLevel.AUTO) {
                    put("thinkingConfig", buildJsonObject {
                        val isGemini3 = profile.modelId.contains(Regex("gemini-3", RegexOption.IGNORE_CASE))
                        if (isGemini3) {
                            put("includeThoughts", true)
                            if (reasoningLevel != ReasoningLevel.AUTO) {
                                put("thinkingLevel", when (reasoningLevel) {
                                    ReasoningLevel.OFF -> "minimal"
                                    ReasoningLevel.LOW -> "low"
                                    ReasoningLevel.MEDIUM -> "medium"
                                    ReasoningLevel.HIGH -> "high"
                                    ReasoningLevel.XHIGH, ReasoningLevel.MAX -> "xhigh"
                                    ReasoningLevel.AUTO -> error("handled above")
                                })
                            }
                        } else if (reasoningLevel == ReasoningLevel.OFF) {
                            if (profile.modelId.contains(Regex("2\\.5.*pro", RegexOption.IGNORE_CASE))) {
                                put("includeThoughts", true)
                            } else {
                                put("thinkingBudget", 0)
                                put("includeThoughts", false)
                            }
                        } else {
                            put("includeThoughts", true)
                            put("thinkingBudget", reasoningLevel.budgetTokens)
                        }
                    })
                }
            })
        }
    }

    private fun anthropicToolUse(tool: ChatPart.Tool) = buildJsonObject {
        if (tool.output == null) throw ProviderRequestException(ProviderRequestProblem.UNFINISHED_TOOL_CALL)
        if (tool.callId.isBlank()) throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID)
        if (tool.name.isBlank()) throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_ARGUMENTS)
        put("type", "tool_use")
        put("id", tool.callId)
        put("name", tool.name)
        put("input", tool.inputObject())
    }

    private fun anthropicToolResult(message: ChatMessage) = buildJsonObject {
        val callId = message.toolCallId?.takeIf(String::isNotBlank)
            ?: throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID)
        val output = message.toolResultText()
        put("type", "tool_result")
        put("tool_use_id", callId)
        put("content", output)
        // Only mark our execution sentinels as failures. A successful tool may legitimately
        // return domain data with an "error" field (for example, a search miss).
        val errorCode = runCatching {
            json.parseToJsonElement(output).jsonObject["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        if (errorCode in setOf("tool_not_executed", "tool_execution_failed", "tool_execution_interrupted", "tool_result_too_large")) {
            put("is_error", true)
        }
    }

    private fun geminiToolUse(tool: ChatPart.Tool) = buildJsonObject {
        if (tool.output == null) throw ProviderRequestException(ProviderRequestProblem.UNFINISHED_TOOL_CALL)
        if (tool.callId.isBlank()) throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID)
        if (tool.name.isBlank()) throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_ARGUMENTS)
        put("functionCall", buildJsonObject {
            put("id", tool.callId)
            put("name", tool.name)
            put("args", tool.inputObject())
        })
    }

    private fun geminiToolResult(message: ChatMessage, toolNames: Map<String, String>) = buildJsonObject {
        val callId = message.toolCallId?.takeIf(String::isNotBlank)
            ?: throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID)
        val name = toolNames[callId]
            ?: throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_ARGUMENTS)
        val output = message.toolResultText()
        put("functionResponse", buildJsonObject {
            put("id", callId)
            put("name", name)
            // Function handlers already return JSON objects. Preserve that structure for Gemini
            // instead of nesting the serialized JSON as a string; plain text still gets a result
            // field, and rejected calls keep their structured error object.
            val structuredResult = runCatching { json.parseToJsonElement(output).jsonObject }.getOrNull()
            put("response", structuredResult ?: buildJsonObject { put("result", output) })
        })
    }

    private fun ChatMessage.toolResultText(): String {
        val unsupported = parts.firstOrNull { it !is ChatPart.Text }
        if (unsupported != null) {
            throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, unsupported::class.simpleName)
        }
        return parts.filterIsInstance<ChatPart.Text>().joinToString("\n") { it.text }
    }

    private fun ChatPart.Tool.inputObject() = runCatching {
        json.parseToJsonElement(inputJson.ifBlank { "{}" }).jsonObject
    }.getOrElse { throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_ARGUMENTS) }

    private fun anthropicImage(uri: String, mimeType: String?) = buildJsonObject {
        put("type", "image")
        val resolved = resolveImageDataUrl(uri, mimeType, imageResolver)
        if (resolved.startsWith("data:")) {
            val mime = resolved.substringAfter("data:").substringBefore(';')
            val data = resolved.substringAfter(",", "")
            if (mime.isBlank() || data.isBlank()) throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
            put("source", buildJsonObject { put("type", "base64"); put("media_type", mime); put("data", data) })
        } else if (resolved.startsWith("https://") || resolved.startsWith("http://")) {
            put("source", buildJsonObject { put("type", "url"); put("url", resolved) })
        } else throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
    }

    private fun geminiImage(uri: String, mimeType: String?) = buildJsonObject {
        val resolved = resolveImageDataUrl(uri, mimeType, imageResolver)
        if (!resolved.startsWith("data:")) throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_PART, "remote image")
        val mime = resolved.substringAfter("data:").substringBefore(';')
        val data = resolved.substringAfter(',', "")
        if (mime.isBlank() || data.isBlank()) throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
        put("inlineData", buildJsonObject { put("mimeType", mime); put("data", data) })
    }

    private fun JsonObject.str(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.num(name: String): Int = this[name]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
}
