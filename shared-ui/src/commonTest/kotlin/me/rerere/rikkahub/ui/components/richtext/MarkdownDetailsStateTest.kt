package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

class MarkdownDetailsStateTest {
    @Test
    fun readsSummaryBodyAndInitialOpenStateFromGfmHtmlBlock() {
        val source = "<details open><summary>Build output</summary>The **full** log is available below.</details>"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val node = assertNotNull(findHtmlBlock(root))
        val details = assertNotNull(markdownDetailsBlock(source, node))

        assertEquals("Build output", details.summary)
        assertEquals("The **full** log is available below.", details.body)
        assertEquals(true, details.initiallyOpen)
    }

    @Test
    fun leavesNonDetailsHtmlAndDetailsWithoutSummaryToTheMarkdownFallback() {
        val source = "<details>Content without summary</details>"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val html = "<div>raw html</div>"
        val htmlRoot = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(html)

        assertNull(findHtmlBlock(root)?.let { markdownDetailsBlock(source, it) })
        assertNull(markdownDetailsBlock(html, assertNotNull(findHtmlBlock(htmlRoot))))
    }

    private fun findHtmlBlock(node: org.intellij.markdown.ast.ASTNode): org.intellij.markdown.ast.ASTNode? {
        if (node.type == MarkdownElementTypes.HTML_BLOCK) return node
        return node.children.firstNotNullOfOrNull(::findHtmlBlock)
    }
}
