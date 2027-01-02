package me.rerere.rikkahub.ui.components.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.shared.core.tools.McpRemotePromptResult

/** Converts text-only MCP prompt results into a draft while keeping message order. */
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
    is JsonArray -> content.map { block ->
        val objectBlock = block as? JsonObject
            ?: throw IllegalArgumentException("MCP prompt contains a content block that cannot be inserted into chat.")
        require(objectBlock.string("type") == "text") {
            "MCP prompt contains non-text content that cannot be inserted into chat."
        }
        objectBlock.string("text")
            ?: throw IllegalArgumentException("MCP prompt contains a text block without text content.")
    }.joinToString("\n").takeIf(String::isNotBlank)
    else -> null
}
