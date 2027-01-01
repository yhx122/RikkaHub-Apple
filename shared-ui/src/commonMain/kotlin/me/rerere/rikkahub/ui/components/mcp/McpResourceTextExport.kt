package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceContent

/** Joins only textual MCP resource blocks and bounds what can be copied to the system clipboard. */
internal fun mcpResourceTextForClipboard(
    contents: List<McpRemoteResourceContent>,
    maxCharacters: Int = MAX_MCP_RESOURCE_CLIPBOARD_CHARACTERS,
): String? {
    require(maxCharacters > 0) { "Clipboard character limit must be positive" }
    val marker = "\n…（复制内容已截断）"
    val payloadLimit = if (maxCharacters > marker.length) maxCharacters - marker.length else maxCharacters
    val output = StringBuilder(minOf(payloadLimit, 1024))
    var hasText = false
    var truncated = false

    for (content in contents) {
        val text = content.text?.takeIf(String::isNotBlank) ?: continue
        if (hasText) {
            val separator = "\n\n"
            val separatorLength = minOf(separator.length, payloadLimit - output.length)
            if (separatorLength < separator.length) {
                output.append(separator.take(separatorLength))
                truncated = true
                break
            }
            output.append(separator)
        }
        hasText = true
        val remaining = payloadLimit - output.length
        if (text.length > remaining) {
            output.append(text.take(remaining))
            truncated = true
            break
        }
        output.append(text)
    }

    if (!hasText) return null
    if (!truncated) return output.toString()
    return if (maxCharacters > marker.length) {
        output.toString().trimEnd() + marker
    } else {
        output.toString().take(maxCharacters).ifEmpty { marker.trimStart().take(maxCharacters) }
    }
}

private const val MAX_MCP_RESOURCE_CLIPBOARD_CHARACTERS = 64 * 1024
