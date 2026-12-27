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

private val HEX_COLOR = Regex("#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
private val RGB_COLOR = Regex("rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*(?:,\\s*(\\d*\\.?\\d+)\\s*)?\\)")
