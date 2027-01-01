package me.rerere.rikkahub.ui.components.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.shared.core.tools.McpRemotePromptResult

/** Converts the text parts of an MCP prompt result into a draft while keeping message order. */
fun mcpPromptDraftText(result: McpRemotePromptResult, maxCharacters: Int = 64_000): String? {
    require(maxCharacters > 0)
    val draft = buildString {
        result.messages.forEach { message ->
            val role = message.string("role")?.takeIf(String::isNotBlank) ?: "assistant"
            val text = message.textContent()?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            if (isNotEmpty()) append("\n\n")
            append("[$role]\n")
            append(text)
        }
    }
    return mcpPromptInsertionText(draft, maxCharacters)
}

/** Returns only non-empty, normalized prompt text that is safe to insert into the chat composer. */
fun mcpPromptInsertionText(draft: String?, maxCharacters: Int = 64_000): String? {
    require(maxCharacters > 0)
    val normalized = draft?.trim()?.takeIf(String::isNotEmpty) ?: return null
    require(normalized.length <= maxCharacters) { "MCP prompt draft exceeds the character limit" }
    return normalized
}

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.textContent(): String? = when (val content = this["content"]) {
    is JsonPrimitive -> content.contentOrNull
    is JsonArray -> content.mapNotNull { block ->
        val objectBlock = block as? JsonObject ?: return@mapNotNull null
        if (objectBlock.string("type") != "text") return@mapNotNull null
        objectBlock.string("text")
    }.joinToString("\n").takeIf(String::isNotBlank)
    else -> null
}
