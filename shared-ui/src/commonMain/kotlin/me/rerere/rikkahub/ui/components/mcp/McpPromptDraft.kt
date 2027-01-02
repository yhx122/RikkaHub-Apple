package me.rerere.rikkahub.ui.components.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.shared.core.attachments.decodeChatImageDataUri
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.tools.McpRemotePromptResult

data class McpPromptDraftContent(
    val text: String,
    val imageParts: List<ChatPart.Image>,
)

private const val MAX_PROMPT_IMAGE_BASE64_CHARACTERS = 24 * 1024 * 1024
private val PROMPT_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/webp")

/** Preserves supported text and raster image content; unsupported binary data fails explicitly. */
internal fun mcpPromptDraftContent(
    result: McpRemotePromptResult,
    maxCharacters: Int = 64_000,
): McpPromptDraftContent? {
    require(maxCharacters > 0)
    val textMessages = mutableListOf<String>()
    val images = mutableListOf<ChatPart.Image>()
    result.messages.forEach { message ->
        val role = message.string("role")?.takeIf(String::isNotBlank) ?: "assistant"
        val parsed = message.contentParts()
        if (parsed.text.isNotBlank()) textMessages += "[$role]\n${parsed.text}"
        images += parsed.images
    }
    val normalizedText = textMessages.joinToString("\n\n").trim()
    require(normalizedText.length <= maxCharacters) { "MCP prompt draft exceeds the character limit" }
    if (normalizedText.isEmpty() && images.isEmpty()) return null
    return McpPromptDraftContent(normalizedText, images)
}

/** Compatibility helper for callers that only accept text; it refuses to drop images. */
fun mcpPromptDraftText(result: McpRemotePromptResult, maxCharacters: Int = 64_000): String? {
    val content = mcpPromptDraftContent(result, maxCharacters) ?: return null
    require(content.imageParts.isEmpty()) { "MCP prompt contains images that cannot be inserted by this text-only action." }
    return content.text
}

/** Returns only non-empty, normalized prompt text that is safe to insert into the chat composer. */
fun mcpPromptInsertionText(draft: String?, maxCharacters: Int = 64_000): String? {
    require(maxCharacters > 0)
    val normalized = draft?.trim()?.takeIf(String::isNotEmpty) ?: return null
    require(normalized.length <= maxCharacters) { "MCP prompt draft exceeds the character limit" }
    return normalized
}

private data class ParsedPromptContent(val text: String = "", val images: List<ChatPart.Image> = emptyList())

private fun JsonObject.contentParts(): ParsedPromptContent = when (val content = this["content"]) {
    is JsonPrimitive -> ParsedPromptContent(text = content.contentOrNull.orEmpty())
    is JsonArray -> {
        val texts = mutableListOf<String>()
        val images = mutableListOf<ChatPart.Image>()
        content.forEach { block ->
            val objectBlock = block as? JsonObject
                ?: throw IllegalArgumentException("MCP prompt contains an invalid content block.")
            when (objectBlock.string("type")) {
                "text" -> texts += objectBlock.requiredString("text", "text block content is missing.")
                "image" -> images += objectBlock.imagePart(
                    objectBlock.requiredString("data", "image data is missing."),
                    objectBlock.requiredString("mimeType", "image MIME type is missing."),
                )
                "resource", "embeddedResource" -> {
                    val resource = objectBlock["resource"] as? JsonObject
                        ?: throw IllegalArgumentException("MCP embedded resource is invalid.")
                    val uri = resource.string("uri")?.takeIf(String::isNotBlank) ?: "unknown URI"
                    resource.string("text")?.let { texts += "[MCP resource: $uri]\n$it" }
                    resource.string("blob")?.let { blob ->
                        val mimeType = resource.requiredString("mimeType", "binary resource MIME type is missing.")
                        if (!mimeType.isImageMimeType()) {
                            throw IllegalArgumentException("MCP prompt contains unsupported binary resource content ($mimeType).")
                        }
                        images += objectBlock.imagePart(blob, mimeType)
                    }
                    if (resource.string("text") == null && resource.string("blob") == null) {
                        throw IllegalArgumentException("MCP embedded resource contains no supported content.")
                    }
                }
                else -> throw IllegalArgumentException("MCP prompt contains unsupported content that cannot be inserted safely.")
            }
        }
        ParsedPromptContent(texts.joinToString("\n"), images)
    }
    else -> ParsedPromptContent()
}

private fun JsonObject.imagePart(base64: String, mimeType: String): ChatPart.Image {
    val normalizedMimeType = mimeType.lowercase()
    require(normalizedMimeType.isImageMimeType()) { "MCP prompt contains unsupported image MIME type." }
    require(base64.isNotEmpty() && base64.length <= MAX_PROMPT_IMAGE_BASE64_CHARACTERS) {
        "MCP prompt image exceeds the 24 MiB base64 limit or is empty."
    }
    val uri = "data:$normalizedMimeType;base64,$base64"
    val decoded = decodeChatImageDataUri(uri)
        ?: throw IllegalArgumentException("MCP prompt image contains invalid or oversized base64 data.")
    return ChatPart.Image(uri, decoded.mimeType)
}

private fun String.isImageMimeType(): Boolean = lowercase() in PROMPT_IMAGE_MIME_TYPES

private fun JsonObject.requiredString(name: String, error: String): String =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: throw IllegalArgumentException("MCP prompt $error")

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
