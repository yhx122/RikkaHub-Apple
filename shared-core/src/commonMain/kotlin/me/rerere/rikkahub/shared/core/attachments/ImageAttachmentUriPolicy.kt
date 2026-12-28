package me.rerere.rikkahub.shared.core.attachments

/** Image previews accept web URLs and plain local file URLs, never file authorities or URL decorations. */
fun isSupportedChatImageUri(uri: String): Boolean = when {
    uri.startsWith("file:", ignoreCase = true) ->
        uri.startsWith("file:///") && '?' !in uri && '#' !in uri && !uri.contains("\\") &&
            uri.none { it.code < 0x20 || it.code == 0x7f }
    uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true) ->
        uri.none { it.code < 0x20 || it.code == 0x7f }
    else -> false
}
