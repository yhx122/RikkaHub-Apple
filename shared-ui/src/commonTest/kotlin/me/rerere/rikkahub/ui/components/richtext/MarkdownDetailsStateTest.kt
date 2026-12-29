package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

class MarkdownDetailsStateTest {
    @Test
    fun readsMultiblockDetailsBodyAndMasksItWithoutShiftingFollowingSource() {
        val source = """<details open>
<summary>Build output</summary>

The **full** log is available below.

- first item
- second item
</details>

After details."""
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val node = assertNotNull(findHtmlBlock(root))
        val details = assertNotNull(markdownDetailsBlock(source, node))
        val document = markdownDetailsDocument(source)

        assertEquals("Build output", details.summary)
        assertEquals("The **full** log is available below.\n\n- first item\n- second item", details.body)
        assertEquals(true, details.initiallyOpen)
        assertEquals(1, document.blocks.size)
        assertEquals(source.length, document.markdown.length)
        assertEquals("After details.", document.markdown.substringAfterLast("\n\n").trim())
        assertTrue(document.markdown.substring(details.startOffset, details.endOffset).contains("<!--d0-->"))
        val maskedRoot = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(document.markdown)
        assertEquals(details.startOffset, assertNotNull(findHtmlBlock(maskedRoot)).startOffset)
    }

    @Test
    fun leavesNonDetailsHtmlAndDetailsWithoutSummaryToTheMarkdownFallback() {
        val source = "<details>Content without summary</details>"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val html = "<div>raw html</div>"
        val htmlRoot = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(html)

        assertNull(findHtmlBlock(root)?.let { markdownDetailsBlock(source, it) })
        assertNull(markdownDetailsBlock(html, assertNotNull(findHtmlBlock(htmlRoot))))
        assertEquals(0, markdownDetailsDocument("```html\n<details><summary>Raw</summary>text</details>\n```").blocks.size)
    }

    private fun findHtmlBlock(node: org.intellij.markdown.ast.ASTNode): org.intellij.markdown.ast.ASTNode? {
        if (node.type == MarkdownElementTypes.HTML_BLOCK) return node
        return node.children.firstNotNullOfOrNull(::findHtmlBlock)
    }
}
