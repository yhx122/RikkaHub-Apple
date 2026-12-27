package me.rerere.rikkahub.ui.components.richtext

/** Returns whether a Markdown link uses a scheme that the chat renderer may open. */
internal fun isSafeMarkdownUri(uri: String): Boolean {
    val scheme = uri.substringBefore(':', missingDelimiterValue = "").lowercase()
    return scheme == "http" || scheme == "https" || scheme == "mailto"
}
