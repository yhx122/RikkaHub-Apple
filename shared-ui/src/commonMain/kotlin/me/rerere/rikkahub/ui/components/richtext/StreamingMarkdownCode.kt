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
            )
            inCode = false
            code.clear()
            language = null
        } else {
            code.append(line)
        }
        start = end
    }

    if (inCode) {
        result += MarkdownStreamSegment.Code(
            language,
            code.toString(),
            isComplete = false,
            closingFence = fenceChar.toString().repeat(fenceLength),
        )
    } else {
        flushText()
    }
    return result
}

/**
 * Compose's Markdown parser waits for a closing fence before creating a code-block node. While a
 * response is streaming, append a synthetic close only for parsing; the visible code payload and
 * clipboard contents remain unchanged because the renderer removes Markdown fence markers.
 */
fun renderableStreamingMarkdown(text: String): String {
    val lastSegment = segmentStreamingMarkdownCode(text).lastOrNull() as? MarkdownStreamSegment.Code
        ?: return text
    if (lastSegment.isComplete) return text
    return buildString(text.length + lastSegment.closingFence.length + 1) {
        append(text)
        if (isNotEmpty() && last() != '\n') append('\n')
        append(lastSegment.closingFence)
    }
}

private data class Fence(val char: Char, val length: Int, val info: String)

private fun parseFence(line: String): Fence? {
    var index = 0
    while (index < line.length && index < 4 && line[index] == ' ') index++
    if (index > 3 || index >= line.length) return null
    val char = line[index]
    if (char != '`' && char != '~') return null
    var end = index
    while (end < line.length && line[end] == char) end++
    val length = end - index
    if (length < 3) return null
    val info = line.substring(end).trim()
    // Backtick fence info strings cannot themselves contain a backtick.
    if (char == '`' && '`' in info) return null
    return Fence(char, length, info)
}
