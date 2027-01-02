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
import me.rerere.rikkahub.shared.core.chat.SseParser

/** OpenAI Responses streaming adapter; request validation and content encoding reuse the chat transport. */
class OpenAiResponsesStreamingProvider(
    private val client: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val imageResolver: LocalImageResolver? = null,
    private val documentResolver: LocalDocumentResolver? = null,
) {
    fun stream(request: OpenAiCompatibleRequest): Flow<ChatStreamEvent> = channelFlow {
        require(request.baseUrl.startsWith("https://") || request.baseUrl.startsWith("http://")) {
            "Base URL must use HTTP or HTTPS"
        }
        val compatible = OpenAiCompatibleStreamingProvider(client, json, imageResolver, documentResolver)
        val requestBody = encodeRequestBody(compatible.encodeRequestBody(request))
        val decoder = OpenAiResponsesEventDecoder(json)
        client.preparePost(endpointUrl(request.baseUrl)) {
            contentType(ContentType.Application.Json)
            openAiRequestHeaders(request).forEach { (name, value) -> header(name, value) }
            setBody(json.encodeToString(JsonObject.serializer(), requestBody))
            timeout { requestTimeoutMillis = 120_000 }
        }.execute { response ->
            if (response.status.value !in 200..299) {
                throw ProviderHttpException(response.status.value, response.safeProviderErrorCode())
            }
            val parser = SseParser()
            val channel = response.bodyAsChannel()
            while (true) {
                val line = channel.readUTF8Line() ?: break
                parser.acceptLine(line)?.let { event -> decoder.accept(event).forEach { send(it) } }
                if (decoder.isFinished) break
            }
            if (!decoder.isFinished) {
                parser.finish()?.let { event -> decoder.accept(event).forEach { send(it) } }
            }
            if (!decoder.isFinished) throw ProviderStreamException()
        }
    }.buffer(0)

    /** Converts the already validated Chat Completions body to the Responses wire shape. */
    internal fun encodeRequestBody(chatBody: JsonObject): JsonObject {
        val instructions = mutableListOf<String>()
        val input = buildJsonArray {
            chatBody["messages"]?.jsonArray.orEmpty().forEach { raw ->
                val message = raw.jsonObject
                val role = message["role"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (role == "system") {
                    message["content"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)?.let(instructions::add)
                } else if (role == "tool") {
                    add(buildJsonObject {
                        put("type", "function_call_output")
                        put("call_id", message["tool_call_id"]?.jsonPrimitive?.contentOrNull.orEmpty())
                        put("output", message["content"] ?: JsonPrimitive(""))
                    })
                } else {
                    val contentIsEmpty = when (val content = message["content"]) {
                        null -> true
                        is JsonPrimitive -> content.contentOrNull.isNullOrBlank()
                        is kotlinx.serialization.json.JsonArray -> content.isEmpty()
                        else -> false
                    }
                    val hasToolCalls = message["tool_calls"]?.let { runCatching { it.jsonArray.isNotEmpty() }.getOrDefault(false) } == true
                    if (!(role == "assistant" && contentIsEmpty && hasToolCalls)) {
                        addResponsesMessage(this, message, role)
                    }
                    if (role == "assistant") {
                        message["reasoning_content"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)?.let { reasoning ->
                            add(buildJsonObject {
                                put("type", "reasoning")
                                put("content", buildJsonArray {
                                    add(buildJsonObject { put("type", "reasoning_text"); put("text", reasoning) })
                                })
                            })
                        }
                        message["tool_calls"]?.jsonArray.orEmpty().forEach { rawCall ->
                            val call = rawCall.jsonObject
                            val function = call["function"]?.jsonObject ?: throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_ARGUMENTS)
                            add(buildJsonObject {
                                put("type", "function_call")
                                put("call_id", call["id"]?.jsonPrimitive?.contentOrNull ?: throw ProviderRequestException(ProviderRequestProblem.MISSING_TOOL_CALL_ID))
                                put("name", function["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
                                put("arguments", function["arguments"]?.jsonPrimitive?.contentOrNull.orEmpty())
                            })
                        }
                    }
                }
            }
        }
        return buildJsonObject {
            chatBody.forEach { (key, value) ->
                when (key) {
                    "messages", "stream_options", "max_tokens", "reasoning_effort" -> Unit
                    "tools" -> value.jsonArray.takeIf { it.isNotEmpty() }?.let { rawTools ->
                        put("tools", buildJsonArray {
                            rawTools.forEach { raw ->
                                val wrapped = raw.jsonObject
                                val function = wrapped["function"]?.jsonObject ?: throw ProviderRequestException(ProviderRequestProblem.INVALID_TOOL_SCHEMA)
                                add(buildJsonObject {
                                    put("type", "function")
                                    function.forEach { (name, fieldValue) -> put(name, fieldValue) }
                                    if (function["strict"] == null) put("strict", false)
                                })
                            }
                        })
                    }
                    "stream" -> put("stream", true)
                    "max_output_tokens" -> put(key, value)
                    else -> put(key, value)
                }
            }
            put("stream", true)
            put("store", false)
            if (chatBody["max_tokens"] != null) put("max_output_tokens", chatBody["max_tokens"]!!)
            chatBody["reasoning_effort"]?.jsonPrimitive?.contentOrNull?.takeUnless { it == "none" }
                ?.let { put("reasoning", buildJsonObject { put("effort", it) }) }
            if (instructions.isNotEmpty()) put("instructions", instructions.joinToString("\n"))
            put("input", input)
        }
    }

    private fun addResponsesMessage(target: kotlinx.serialization.json.JsonArrayBuilder, message: JsonObject, role: String) {
        val content = message["content"] ?: JsonPrimitive("")
        target.add(buildJsonObject {
            put("role", role)
            if (content is JsonPrimitive) {
                put("content", content)
            } else {
                put("content", buildJsonArray {
                    content.jsonArray.forEach { part ->
                        val objectPart = part.jsonObject
                        val type = objectPart["type"]?.jsonPrimitive?.contentOrNull
                        if (type == "image_url") {
                            val image = objectPart["image_url"]?.jsonObject
                            add(buildJsonObject {
                                put("type", "input_image")
                                put("image_url", image?.get("url") ?: JsonPrimitive(""))
                                image?.get("detail")?.let { put("detail", it) }
                            })
                        } else {
                            add(buildJsonObject {
                                put("type", if (role == "assistant") "output_text" else "input_text")
                                put("text", objectPart["text"] ?: JsonPrimitive(""))
                            })
                        }
                    }
                })
            }
        })
    }

    internal fun endpointUrl(baseUrl: String): String {
        val base = baseUrl.trimEnd('/')
        val host = runCatching { Url(base).host.lowercase() }.getOrElse { throw IllegalArgumentException("Base URL must be a valid HTTP(S) URL") }
        require(host.isNotBlank()) { "Base URL must be a valid HTTP(S) URL" }
        return when {
            base.endsWith("/responses", ignoreCase = true) -> base
            base.endsWith("/chat/completions", ignoreCase = true) -> base.dropLast("/chat/completions".length) + "/responses"
            else -> "$base/responses"
        }
    }
}
