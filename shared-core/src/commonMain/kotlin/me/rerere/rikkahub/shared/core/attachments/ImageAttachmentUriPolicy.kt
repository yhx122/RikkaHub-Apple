package me.rerere.rikkahub.shared.core.attachments

data class DecodedChatImageData(val mimeType: String, val bytes: ByteArray)

private const val MAX_CHAT_IMAGE_DATA_BYTES = 24 * 1024 * 1024
private const val MAX_CHAT_IMAGE_DATA_BASE64_CHARS = ((MAX_CHAT_IMAGE_DATA_BYTES + 2) / 3) * 4
private val CHAT_IMAGE_DATA_MIME_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/webp")

/** Strictly decodes an allowed bounded raster image data URI, rejecting parameters and noncanonical Base64. */
fun decodeChatImageDataUri(uri: String): DecodedChatImageData? {
    if (!uri.startsWith("data:", ignoreCase = true)) return null
    val comma = uri.indexOf(',')
    if (comma < 0 || uri.indexOf(',', comma + 1) >= 0) return null
    val header = uri.substring(5, comma)
    val separator = header.indexOf(';')
    if (separator <= 0 || header.substring(separator + 1) != "base64") return null
    val mimeType = header.substring(0, separator).lowercase()
    if (mimeType !in CHAT_IMAGE_DATA_MIME_TYPES) return null
    val encoded = uri.substring(comma + 1)
    if (encoded.isEmpty() || encoded.length > MAX_CHAT_IMAGE_DATA_BASE64_CHARS || encoded.length % 4 != 0) return null

    val padding = when {
        encoded.endsWith("==") -> 2
        encoded.endsWith("=") -> 1
        else -> 0
    }
    val decodedSize = encoded.length / 4 * 3 - padding
    if (decodedSize <= 0 || decodedSize > MAX_CHAT_IMAGE_DATA_BYTES) return null
    val bytes = ByteArray(decodedSize)
    var output = 0
    var index = 0
    while (index < encoded.length) {
        val lastGroup = index == encoded.length - 4
        val a = base64Value(encoded[index])
        val b = base64Value(encoded[index + 1])
        val c = if (encoded[index + 2] == '=' && lastGroup && padding == 2) 0 else base64Value(encoded[index + 2])
        val d = if (encoded[index + 3] == '=' && lastGroup && padding > 0) 0 else base64Value(encoded[index + 3])
        if (a < 0 || b < 0 || c < 0 || d < 0) return null
        if (padding == 2 && lastGroup && (b and 0x0f) != 0) return null
        if (padding == 1 && lastGroup && (c and 0x03) != 0) return null
        bytes[output++] = ((a shl 2) or (b shr 4)).toByte()
        if (output < decodedSize) bytes[output++] = ((b shl 4) or (c shr 2)).toByte()
        if (output < decodedSize) bytes[output++] = ((c shl 6) or d).toByte()
        index += 4
    }
    return DecodedChatImageData(mimeType, bytes)
}

private fun base64Value(character: Char): Int = when (character) {
    in 'A'..'Z' -> character.code - 'A'.code
    in 'a'..'z' -> character.code - 'a'.code + 26
    in '0'..'9' -> character.code - '0'.code + 52
    '+' -> 62
    '/' -> 63
    else -> -1
}

/** Image previews accept web URLs, plain local file URLs, and bounded raster data URIs. */
fun isSupportedChatImageUri(uri: String): Boolean = when {
    uri.startsWith("data:", ignoreCase = true) -> decodeChatImageDataUri(uri) != null
    uri.startsWith("file:", ignoreCase = true) ->
        uri.startsWith("file:///") && '?' !in uri && '#' !in uri && !uri.contains("\\") &&
            uri.none { it.code < 0x20 || it.code == 0x7f }
    uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true) ->
        uri.none { it.code < 0x20 || it.code == 0x7f }
    else -> false
}
