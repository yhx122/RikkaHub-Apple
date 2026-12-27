package me.rerere.rikkahub.ui.components.richtext

/** Pure decision used by the BetterText citation inline decoration. */
sealed interface CitationDecoration {
    data object NotCitation : CitationDecoration
    data object SuppressInvalidCitation : CitationDecoration
    data class Render(val domain: String, val id: String) : CitationDecoration
    data class RenderUrl(val domain: String, val url: String) : CitationDecoration
}

/**
 * Maps a Markdown link's plain label and destination to the rendering decision used by upstream
 * `Markdown.kt`'s `citationWidget`. The Compose/BetterText styling and click binding stay in the
 * platform renderer; this common helper keeps citation recognition and validation portable.
 */
fun citationDecoration(label: String, destination: String): CitationDecoration {
    if (!label.startsWith("citation,")) return CitationDecoration.NotCitation
    val domain = label.substringAfter("citation,")
    if (destination.length == CITATION_ID_LENGTH) return CitationDecoration.Render(domain, destination.trim())
    if (destination.startsWith("https://", ignoreCase = true) && isSafeMarkdownUri(destination)) {
        return CitationDecoration.RenderUrl(domain, destination)
    }
    return CitationDecoration.SuppressInvalidCitation
}

private const val CITATION_ID_LENGTH = 6
