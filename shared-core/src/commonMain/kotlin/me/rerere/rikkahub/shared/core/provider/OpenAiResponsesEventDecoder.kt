package me.rerere.rikkahub.shared.core.provider

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.SseEvent

/** Decodes OpenAI Responses API SSE events into the existing shared chat stream boundary. */
class OpenAiResponsesEventDecoder(
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val toolCallIdsByItemId = mutableMapOf<String, String>()
    private val toolIndicesByItemId = mutableMapOf<String, Int>()
    private val toolArgumentsSeen = mutableSetOf<String>()
    private var nextToolIndex = 0
    private var finished = false

    val isFinished: Boolean get() = finished

    fun accept(event: SseEvent): List<ChatStreamEvent> {
        if (finished) return emptyList()
        if (event.data == "[DONE]") return finish(null)
        val payload = runCatching { json.parseToJsonElement(event.data).jsonObject }
            .getOrElse { throw ProviderStreamException() }
        if (payload["error"] != null) throw ProviderStreamException()
        val type = payload.string("type") ?: event.event ?: throw ProviderStreamException()
        return when (type) {
            "response.output_text.delta" -> payload.string("delta")?.takeIf(String::isNotEmpty)
                ?.let { listOf(ChatStreamEvent.TextDelta(it)) }.orEmpty()
            "response.reasoning_summary_text.delta",
            "response.reasoning_text.delta" -> payload.string("delta")?.takeIf(String::isNotEmpty)
                ?.let { listOf(ChatStreamEvent.ReasoningDelta(it)) }.orEmpty()
            "response.output_item.added" -> startToolCall(payload)
            "response.function_call_arguments.delta" -> appendToolArguments(payload, done = false)
            "response.function_call_arguments.done" -> appendToolArguments(payload, done = true)
            "response.completed" -> terminal(payload, "completed")
            "response.incomplete" -> terminal(payload, "incomplete")
            "response.failed", "error" -> throw ProviderStreamException()
            else -> emptyList()
        }
    }

    fun finish(reason: String? = null): List<ChatStreamEvent> {
        if (finished) return emptyList()
        finished = true
        return listOf(ChatStreamEvent.Finished(reason))
    }

    private fun startToolCall(payload: JsonObject): List<ChatStreamEvent> {
        val item = payload["item"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: return emptyList()
        if (item.string("type") != "function_call") return emptyList()
        val itemId = item.string("id")?.takeIf(String::isNotBlank) ?: throw ProviderStreamException()
        val callId = item.string("call_id")?.takeIf(String::isNotBlank) ?: itemId
        val name = item.string("name")?.takeIf(String::isNotBlank) ?: throw ProviderStreamException()
        val index = payload.int("output_index") ?: nextToolIndex
        nextToolIndex = maxOf(nextToolIndex, index + 1)
        toolCallIdsByItemId[itemId] = callId
        toolIndicesByItemId[itemId] = index
        val initialArguments = item.string("arguments").orEmpty()
        if (initialArguments.isNotEmpty()) toolArgumentsSeen += itemId
        return listOf(ChatStreamEvent.ToolCallDelta(index, callId, name, initialArguments))
    }

    private fun appendToolArguments(payload: JsonObject, done: Boolean): List<ChatStreamEvent> {
        val itemId = payload.string("item_id")
        val index = itemId?.let(toolIndicesByItemId::get) ?: payload.int("output_index") ?: return emptyList()
        val callId = itemId?.let(toolCallIdsByItemId::get)
        val arguments = payload.string(if (done) "arguments" else "delta").orEmpty()
        if (done && itemId != null && itemId in toolArgumentsSeen) return emptyList()
        if (arguments.isEmpty()) return emptyList()
        if (itemId != null) toolArgumentsSeen += itemId
        return listOf(ChatStreamEvent.ToolCallDelta(index, callId, null, arguments))
    }

    private fun terminal(payload: JsonObject, reason: String): List<ChatStreamEvent> {
        val response = payload["response"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val usage = response?.get("usage")?.let { runCatching { it.jsonObject }.getOrNull() }
        val events = buildList {
            usage?.let {
                val input = it.int("input_tokens") ?: 0
                val output = it.int("output_tokens") ?: 0
                val cached = it["input_tokens_details"]?.let { raw -> runCatching { raw.jsonObject.int("cached_tokens") }.getOrNull() } ?: 0
                add(ChatStreamEvent.Usage(ChatUsage(
                    promptTokens = input,
                    completionTokens = output,
                    cachedTokens = cached,
                    totalTokens = input + output,
                )))
            }
            addAll(finish(reason))
        }
        return events
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun JsonObject.int(key: String): Int? =
        runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull()
}
