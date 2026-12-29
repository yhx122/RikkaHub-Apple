package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import ru.wertik.orcex.core.LatexParser
import ru.wertik.orcex.layout.DrawCommand
import ru.wertik.orcex.layout.GlyphMetrics
import ru.wertik.orcex.layout.MathFontMetrics
import ru.wertik.orcex.layout.MathLayoutEngine
import ru.wertik.orcex.layout.MathStyle

class GfmMathSpansTest {
    @Test
    fun parsesInlineAndBlockMathButLeavesCodeLiteral() {
        val markdown = "Text \$x^2\$ and `code \$literal\$`.\n\n\$\$\n\\frac{1}{2}\n\$\$\n\n```kotlin\nval source = \"\$notMath\$\"\n```"

        val spans = gfmMathSpans(markdown)

        assertEquals(listOf("x^2", "\\frac{1}{2}"), spans.map { it.formula })
        assertEquals(listOf(false, true), spans.map { it.isBlock })
    }

    @Test
    fun disabledRenderingReturnsNoMathSpans() {
        assertTrue(gfmMathSpans("\$x\$ and \$\$y\$\$", enabled = false).isEmpty())
    }

    @Test
    fun parserAndLayoutProduceActualFractionDrawCommands() {
        val layout = MathLayoutEngine(FixedMetrics).layout(LatexParser().parse("\\frac{a}{b}"), MathStyle(fontSize = 24f))

        assertTrue(layout.width > 0f)
        assertTrue(layout.height > 0f)
        assertTrue(layout.commands.any { it is DrawCommand.Line })
        assertEquals(setOf("𝑎", "𝑏"), layout.commands.filterIsInstance<DrawCommand.Text>().map { it.value }.toSet())
    }

    @Test
    fun gfmInlineAndDisplaySpansReachOrcexLayoutWithDisplaySizing() {
        val spans = gfmMathSpans("Inline: \$x^2\$\n\n\$\$\n\\frac{a}{b}\n\$\$")
        val engine = MathLayoutEngine(FixedMetrics)
        val inline = assertNotNull(layoutGfmMathSpan(spans.single { !it.isBlock }, engine, fontSizePx = 20f))
        val display = assertNotNull(layoutGfmMathSpan(spans.single { it.isBlock }, engine, fontSizePx = 20f))

        assertTrue(display.height > inline.height)
        assertTrue(display.commands.any { it is DrawCommand.Line })
    }

    @Test
    fun gfmParserDefinesBothMathNodeTypes() {
        assertEquals("INLINE_MATH", GFMElementTypes.INLINE_MATH.name)
        assertEquals("BLOCK_MATH", GFMElementTypes.BLOCK_MATH.name)
        assertTrue(MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString("\$x\$").children.isNotEmpty())
    }

    @Test
    fun unfinishedMultilineDisplayMathGetsOnlyAParserClosingDelimiter() {
        val source = "Before:\n\n\$\$\n\\frac{a}{b}"

        val renderable = renderableStreamingMarkdown(source)

        assertEquals("\$\$", renderable.substringAfterLast('\n'))
        assertEquals("\\frac{a}{b}", gfmMathSpans(renderable).single().formula)
        assertEquals(source, renderable.substringBeforeLast("\n\$\$"))
    }

    @Test
    fun closedDisplayMathAndUnmatchedDollarSignsInFencedCodeStayUnchanged() {
        val closed = "\$\$\nx^2\n\$\$"
        val fenced = "```text\n\$\$\nnot math\n````"

        assertEquals(closed, renderableStreamingMarkdown(closed))
        assertEquals(fenced, renderableStreamingMarkdown(fenced))
    }

    private object FixedMetrics : MathFontMetrics {
        override fun measure(text: String, style: MathStyle) =
            GlyphMetrics(width = text.length * style.fontSize * 0.6f, ascent = style.fontSize * 0.8f, descent = style.fontSize * 0.2f)
    }
}
