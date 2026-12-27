package me.rerere.rikkahub.ui.components.richtext

import io.ktor.http.Url

/** Returns whether a Markdown link uses a scheme that the chat renderer may open. */
internal fun isSafeMarkdownUri(uri: String): Boolean {
    if (uri.isBlank() || uri.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return false
    val scheme = uri.substringBefore(':', missingDelimiterValue = "").lowercase()
    return when (scheme) {
        "http", "https" -> runCatching {
            if (!uri.startsWith("$scheme://", ignoreCase = true)) return false
            val authority = uri.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
            if (authority.isBlank()) return false
            val parsed = Url(uri)
            parsed.protocol.name == scheme && !parsed.host.isNullOrBlank() &&
                parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty()
        }.getOrDefault(false)
        "mailto" -> {
            val address = uri.substringAfter(':', "").substringBefore('?').substringBefore('#')
            val at = address.indexOf('@')
            at > 0 && at == address.lastIndexOf('@') && at < address.lastIndex &&
                address.none { it.isWhitespace() }
        }
        else -> false
    }
}

internal fun markdownUriOpenFailureMessage(uriAllowed: Boolean, openFailed: Boolean): String? = when {
    !uriAllowed -> "链接地址不安全，未打开"
    openFailed -> "无法打开此链接"
    else -> null
}
