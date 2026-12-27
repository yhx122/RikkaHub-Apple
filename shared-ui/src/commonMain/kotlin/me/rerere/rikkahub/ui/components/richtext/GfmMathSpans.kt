package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import ru.wertik.orcex.core.LatexParser
import ru.wertik.orcex.layout.MathLayout
import ru.wertik.orcex.layout.MathLayoutEngine
import ru.wertik.orcex.layout.MathStyle

internal data class GfmMathSpan(
    val startOffset: Int,
    val endOffset: Int,
    val formula: String,
    val isBlock: Boolean,
) {
    val inlineContentId: String get() = "rikkahub-math-$startOffset-$endOffset"
}

/** Finds only math nodes produced by the GFM parser, so code spans and fenced code remain literal. */
internal fun gfmMathSpans(markdown: String, enabled: Boolean = true): List<GfmMathSpan> {
    if (!enabled || markdown.isEmpty()) return emptyList()
    val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(markdown)
    val result = mutableListOf<GfmMathSpan>()

    fun visit(node: org.intellij.markdown.ast.ASTNode) {
        val isInline = node.type == GFMElementTypes.INLINE_MATH
        val isBlock = node.type == GFMElementTypes.BLOCK_MATH
        if (isInline || isBlock) {
            val delimiter = if (isBlock) "\$\$" else "\$"
            val raw = markdown.substring(node.startOffset, node.endOffset)
            val formula = raw.removePrefix(delimiter).removeSuffix(delimiter).trim()
            if (formula.isNotEmpty()) {
                result += GfmMathSpan(node.startOffset, node.endOffset, formula, isBlock)
            }
        } else {
            node.children.forEach(::visit)
        }
    }

    root.children.forEach(::visit)
    return result
}

/** Orcex adapter for one GFM formula; malformed or unsupported input falls back to Markdown text. */
internal fun layoutGfmMathSpan(
    span: GfmMathSpan,
    engine: MathLayoutEngine,
    fontSizePx: Float,
): MathLayout? = runCatching {
    val multiplier = if (span.isBlock) 1.2f else 1f
    engine.layout(LatexParser().parse(span.formula), MathStyle(fontSize = fontSizePx * multiplier))
}.getOrNull()
