package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import kotlin.math.roundToInt

internal data class RgbaColorCode(val red: Int, val green: Int, val blue: Int, val alpha: Int) {
    val accessibleLabel: String get() = "颜色 #${red.toString(16).padStart(2, '0')}${green.toString(16).padStart(2, '0')}${blue.toString(16).padStart(2, '0')}${if (alpha == 255) "" else alpha.toString(16).padStart(2, '0')}"
}

internal data class GfmInlineColorSpan(
    val startOffset: Int,
    val endOffset: Int,
    val color: RgbaColorCode,
) {
    val inlineContentId: String get() = "rikkahub-inline-color-$startOffset-$endOffset"
}

internal data class GfmTextColorSpan(
    val startOffset: Int,
    val endOffset: Int,
    val color: RgbaColorCode,
) {
    val inlineContentId: String get() = "rikkahub-text-color-$startOffset-$endOffset"
}

internal fun parseMarkdownColorCode(source: String): RgbaColorCode? {
    val value = source.trim()
    HEX_COLOR.matchEntire(value)?.let { match ->
        var digits = match.groupValues[1]
        if (digits.length <= 4) digits = digits.map { "$it$it" }.joinToString("")
        if (digits.length == 6) digits += "FF"
        val rgba = digits.toLongOrNull(16) ?: return null
        return RgbaColorCode(
            red = ((rgba shr 24) and 0xFF).toInt(),
            green = ((rgba shr 16) and 0xFF).toInt(),
            blue = ((rgba shr 8) and 0xFF).toInt(),
            alpha = (rgba and 0xFF).toInt(),
        )
    }
    RGB_COLOR.matchEntire(value)?.let { match ->
        val channels = match.groupValues.drop(1).take(3).map(String::toInt)
        if (channels.any { it !in 0..255 }) return null
        val alpha = match.groupValues[4].takeIf(String::isNotEmpty)?.toFloatOrNull() ?: 1f
        if (!alpha.isFinite() || alpha !in 0f..1f) return null
        return RgbaColorCode(channels[0], channels[1], channels[2], (alpha * 255).roundToInt())
    }
    return null
}

internal fun gfmInlineColorSpans(markdown: String): List<GfmInlineColorSpan> {
    if (markdown.isEmpty()) return emptyList()
    val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(markdown)
    val result = mutableListOf<GfmInlineColorSpan>()

    fun visit(node: ASTNode) {
        if (node.type == MarkdownElementTypes.CODE_SPAN) {
            val source = markdown.substring(node.startOffset, node.endOffset)
            val delimiterSize = source.takeWhile { it == '`' }.length
            val code = source.substring(delimiterSize, source.length - delimiterSize).trim()
            parseMarkdownColorCode(code)?.let { color ->
                result += GfmInlineColorSpan(node.startOffset, node.endOffset, color)
            }
            return
        }
        node.children.forEach(::visit)
    }

    root.children.forEach(::visit)
    return result
}

/** Mirrors BetterText text decorations while excluding code spans and fenced code. */
internal fun gfmTextColorSpans(markdown: String): List<GfmTextColorSpan> {
    if (markdown.isEmpty()) return emptyList()
    val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(markdown)
    val excludedRanges = mutableListOf<IntRange>()

    fun visit(node: ASTNode) {
        if (node.type == MarkdownElementTypes.CODE_SPAN ||
            node.type == MarkdownElementTypes.CODE_FENCE ||
            node.type == MarkdownElementTypes.CODE_BLOCK
        ) {
            if (node.endOffset > node.startOffset) excludedRanges += node.startOffset until node.endOffset
            return
        }
        if ((node.type == MarkdownElementTypes.LINK_TEXT ||
                node.type == MarkdownElementTypes.LINK_DESTINATION) && node.endOffset > node.startOffset
        ) {
            excludedRanges += node.startOffset until node.endOffset
        }
        node.children.forEach(::visit)
    }

    root.children.forEach(::visit)
    val candidates = findPlainTextColors(markdown, 0, markdown)
    println("color candidates=$candidates excluded=$excludedRanges")
    return candidates
        .filterNot { (start, end, _) -> excludedRanges.any { range -> start <= range.last && end > range.first } }
        .map { (start, end, color) -> GfmTextColorSpan(start, end, color) }
}

private fun findPlainTextColors(text: String, absoluteStart: Int, markdown: String): List<Triple<Int, Int, RgbaColorCode>> {
    val result = mutableListOf<Triple<Int, Int, RgbaColorCode>>()
    RGB_COLOR.findAll(text).forEach { match ->
        val start = match.range.first
        val end = match.range.last + 1
        if (isWordCharacter(markdown.getOrNull(absoluteStart + start - 1)) ||
            isWordCharacter(markdown.getOrNull(absoluteStart + end))
        ) return@forEach
        parseMarkdownColorCode(match.value)?.let { color -> result += Triple(start, end, color) }
    }
    var index = 0
    while (index < text.length) {
        val start = index
        val source = when {
            text[index] == '#' && !isWordOrAmpersand(markdown.getOrNull(absoluteStart + index - 1)) -> {
                val hexLength = when {
                    hasHexDigits(text, index + 1, 8) && !isWordCharacter(markdown.getOrNull(absoluteStart + index + 9)) -> 8
                    hasHexDigits(text, index + 1, 6) && !isWordCharacter(markdown.getOrNull(absoluteStart + index + 7)) -> 6
                    else -> 0
                }
                if (hexLength == 0) null else text.substring(index, index + hexLength + 1)
            }
            else -> null
        }
        val color = source?.let(::parseMarkdownColorCode)
        if (source != null && color != null) {
            result += Triple(start, start + source.length, color)
            index += source.length
        } else {
            index++
        }
    }
    return result.sortedBy { it.first }
}

private fun hasHexDigits(text: String, start: Int, count: Int): Boolean =
    start + count <= text.length && (start until start + count).all { text[it].digitToIntOrNull(16) != null }

private fun isWordOrAmpersand(character: Char?): Boolean = isWordCharacter(character) || character == '&'

private fun isWordCharacter(character: Char?): Boolean = character != null &&
    (character.isLetterOrDigit() || character == '_')

private val HEX_COLOR = Regex("#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
private val RGB_COLOR = Regex("rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*(?:,\\s*(\\d*\\.?\\d+)\\s*)?\\)")
