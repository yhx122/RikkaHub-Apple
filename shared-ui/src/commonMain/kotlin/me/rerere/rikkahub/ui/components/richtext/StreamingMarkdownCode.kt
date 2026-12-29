package me.rerere.rikkahub.ui.components.richtext

/** A piece of Markdown text or a fenced code block while a response is streaming. */
sealed interface MarkdownStreamSegment {
    data class Text(val content: String) : MarkdownStreamSegment

    /** [isComplete] is false until a matching closing fence has arrived. */
    data class Code(
        val language: String?,
        val content: String,
        val isComplete: Boolean,
        /** Exact closing marker needed to make an unfinished block render as code. */
        val closingFence: String,
        /** Blockquote container prefix needed when this fence is inside a GFM quote. */
        val closingPrefix: String = "",
    ) : MarkdownStreamSegment
}

/**
 * Splits Markdown into plain text and fenced code blocks. Unclosed fences are returned as code
 * with `isComplete = false`, so a streaming renderer can update the block without waiting for its
 * closing marker. Fence lines use CommonMark's three-space indentation and matching marker rules.
 */
fun segmentStreamingMarkdownCode(text: String): List<MarkdownStreamSegment> {
    if (text.isEmpty()) return emptyList()

    val result = mutableListOf<MarkdownStreamSegment>()
    val plain = StringBuilder()
    val code = StringBuilder()
    var inCode = false
    var fenceChar = '\u0000'
    var fenceLength = 0
    var language: String? = null
    var closingPrefix = ""

    fun flushText() {
        if (plain.isNotEmpty()) {
            result += MarkdownStreamSegment.Text(plain.toString())
            plain.clear()
        }
    }

    // Preserve line endings in content. A final unterminated line is still inspected, which is
    // important when the opening fence itself is the latest streaming chunk.
    var start = 0
    while (start < text.length) {
        val newline = text.indexOf('\n', start)
        val end = if (newline < 0) text.length else newline + 1
        val line = text.substring(start, end)
        val lineBody = line.removeSuffix("\n").removeSuffix("\r")
        val marker = parseFence(lineBody)

        if (!inCode) {
            if (marker != null) {
                flushText()
                inCode = true
                fenceChar = marker.char
                fenceLength = marker.length
                closingPrefix = marker.containerPrefix
                language = marker.info.substringBefore(' ').substringBefore('\t').takeIf { it.isNotBlank() }
                code.clear()
            } else {
                plain.append(line)
            }
        } else if (marker != null && marker.char == fenceChar && marker.length >= fenceLength && marker.info.isBlank()) {
            result += MarkdownStreamSegment.Code(
                language,
                code.toString(),
                isComplete = true,
                closingFence = marker.char.toString().repeat(marker.length),
                closingPrefix = closingPrefix,
            )
            inCode = false
            code.clear()
            language = null
        } else {
            code.append(if (closingPrefix.isNotEmpty()) line.removePrefix(closingPrefix) else line)
        }
        start = end
    }

    if (inCode) {
        result += MarkdownStreamSegment.Code(
            language,
            code.toString(),
            isComplete = false,
            closingFence = fenceChar.toString().repeat(fenceLength),
            closingPrefix = closingPrefix,
        )
    } else {
        flushText()
    }
    return result
}

/**
 * Compose's Markdown parser waits for a closing fence or display-math delimiter before rendering
 * those blocks. While a response is streaming, append synthetic closes only for parsing; visible
 * code and LaTeX payloads remain unchanged because the Markdown renderer consumes the delimiters.
 */
fun renderableStreamingMarkdown(text: String): String {
    val lastSegment = segmentStreamingMarkdownCode(text).lastOrNull() as? MarkdownStreamSegment.Code
    val codeClosed = if (lastSegment == null || lastSegment.isComplete) text else {
        buildString(text.length + lastSegment.closingFence.length + lastSegment.closingPrefix.length + 1) {
            append(text)
            if (isNotEmpty() && last() != '\n') append('\n')
            append(lastSegment.closingPrefix)
            append(lastSegment.closingFence)
        }
    }
    return renderableStreamingBlockMath(codeClosed)
}

private data class Fence(val char: Char, val length: Int, val info: String, val containerPrefix: String = "")

private fun parseFence(line: String): Fence? {
    var index = 0
    while (index < line.length && index < 4 && line[index] == ' ') index++
    if (index > 3 || index >= line.length) return null
    val prefixStart = 0
    var quoted = false
    while (index < line.length && line[index] == '>') {
        quoted = true
        index++
        if (index < line.length && line[index] == ' ') index++
        var contentIndent = 0
        while (index < line.length && line[index] == ' ' && contentIndent < 3) {
            index++
            contentIndent++
        }
    }
    if (index >= line.length) return null
    val char = line[index]
    if (char != '`' && char != '~') return null
    var end = index
    while (end < line.length && line[end] == char) end++
    val length = end - index
    if (length < 3) return null
    val info = line.substring(end).trim()
    // Backtick fence info strings cannot themselves contain a backtick.
    if (char == '`' && '`' in info) return null
    val containerPrefix = if (quoted) line.substring(prefixStart, index) else ""
    return Fence(char, length, info, containerPrefix)
}
