package me.rerere.rikkahub.ui.components.speech

internal fun assistantSpeechActionLabel(speaking: Boolean, failed: Boolean): String = when {
    failed -> "系统朗读不可用"
    speaking -> "停止朗读"
    else -> "系统朗读"
}

/**
 * Produces readable prose for the local system synthesizer from a Markdown response.
 * Code, math, and image payloads are omitted; link labels and ordinary prose are kept.
 */
internal fun assistantSpeechText(markdown: String): String {
    var inFence = false
    var fenceMarker = ""
    var inDisplayMath = false
    val prose = buildList {
        for (line in markdown.lineSequence()) {
            val trimmed = line.trimStart()
            val marker = when {
                trimmed.startsWith("```") -> "```"
                trimmed.startsWith("~~~") -> "~~~"
                else -> ""
            }
            if (marker.isNotEmpty()) {
                if (!inFence) {
                    inFence = true
                    fenceMarker = marker
                } else if (marker == fenceMarker) {
                    inFence = false
                    fenceMarker = ""
                }
                continue
            }
            if (inFence) continue
            if (trimmed.startsWith("\$\$")) {
                inDisplayMath = !inDisplayMath
                continue
            }
            if (inDisplayMath) continue

            val withoutImages = line.replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")
            val withLinkLabels = Regex("\\[([^]]+)]\\([^)]*\\)").replace(withoutImages) { it.groupValues[1] }
            val withoutInlineCode = withLinkLabels.replace(Regex("`+[^`]*`+"), "")
            val withoutInlineMath = withoutInlineCode.replace(Regex("\\\$[^\$\\n]+\\\$"), "")
            val readable = withoutInlineMath
                .replace(Regex("^\\s{0,3}(?:#{1,6}\\s+|>\\s?|[-+*]\\s+|\\d+[.)]\\s+)"), "")
                .replace(Regex("\\*\\*(.*?)\\*\\*|__(.*?)__|~~(.*?)~~|\\*([^*]+)\\*")) { match ->
                    (1..4).firstNotNullOfOrNull { group -> match.groups[group]?.value } ?: match.value
                }
                .replace('|', ' ')
                .trim()
            if (readable.isNotEmpty()) add(readable)
        }
    }
    return prose.joinToString("\n").replace(Regex("[ \\t]{2,}"), " ").trim()
}
