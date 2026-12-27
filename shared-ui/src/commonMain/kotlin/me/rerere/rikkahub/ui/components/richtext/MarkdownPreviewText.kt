package me.rerere.rikkahub.ui.components.richtext

/**
 * Produces the compact, single-line text used for a Markdown message preview.
 *
 * This preserves the upstream preview behavior: inspect only a bounded prefix, remove common
 * Markdown decorations, collapse whitespace, then cap the displayed result. It intentionally
 * does not parse full Markdown or HTML.
 *
 * Source: `app/src/main/java/me/rerere/rikkahub/data/model/Conversation.kt`,
 * `String.toPreviewLine()` (upstream 3.4.1). The conversation and Android message model
 * dependencies are omitted so this text-processing operation is usable from common UI code.
 */
fun markdownPreviewLine(text: String, maxLength: Int = DEFAULT_PREVIEW_MAX_LENGTH): String {
    require(maxLength >= 0) { "maxLength must be non-negative" }
    return text.take(maxLength * PREVIEW_SCAN_MULTIPLIER)
        .replace(PREVIEW_MARKDOWN_NOISE) { it.groupValues[1] }
        // A bounded prefix can cut through a very long link destination. Keep its label rather
        // than showing a raw URL tail in the conversation list preview.
        .replace(PREVIEW_DANGLING_LINK) { it.groupValues[1] }
        .replace(PREVIEW_WHITESPACE, " ")
        .trim()
        .take(maxLength)
}

private const val DEFAULT_PREVIEW_MAX_LENGTH = 100
private const val PREVIEW_SCAN_MULTIPLIER = 20

// Kept in sync with upstream Conversation.kt's PreviewMarkdownNoise expression.
private val PREVIEW_MARKDOWN_NOISE =
    Regex(
        "```[\\w-]*|`|\\*\\*|__|~~|^\\s{0,3}#{1,6}\\s+|^\\s{0,3}>\\s?|!?\\[([^\\]]*)]\\([^)]*\\)",
        RegexOption.MULTILINE,
    )
private val PREVIEW_WHITESPACE = Regex("\\s+")
private val PREVIEW_DANGLING_LINK = Regex("!?\\[([^\\]]*)]\\([^)]*$")
