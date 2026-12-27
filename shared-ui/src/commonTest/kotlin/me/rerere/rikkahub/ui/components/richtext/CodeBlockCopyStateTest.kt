package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

class CodeBlockCopyStateTest {
    @Test
    fun copyActionReportsAccessibleCompletionState() {
        assertEquals("复制代码", codeBlockCopyLabel(copied = false))
        assertEquals("已复制代码", codeBlockCopyLabel(copied = true))
    }

    @Test
    fun clipboardTextPreservesOnlyRendererSuppliedCodePayload() {
        val payload = "  val answer = 42\n\n"
        assertEquals(payload, codeBlockClipboardText(payload))
    }

    @Test
    fun fencedLanguageIsIncludedInCopyAccessibilityDescription() {
        val source = "```Kotlin title=Sample\nval answer = 42\n```"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val fence = assertNotNull(findNode(root) { it.type == MarkdownElementTypes.CODE_FENCE })

        assertEquals("Kotlin", markdownCodeBlockLanguage(source, fence))
        assertEquals("复制Kotlin 代码", codeBlockCopyAccessibilityDescription("Kotlin", copied = false))
        assertEquals("已复制Kotlin 代码", codeBlockCopyAccessibilityDescription("Kotlin", copied = true))
    }

    @Test
    fun indentedOrUnlabeledCodeUsesGenericAccessibleCopyDescription() {
        assertEquals("复制代码", codeBlockCopyAccessibilityDescription(null, copied = false))
    }

    private fun findNode(node: org.intellij.markdown.ast.ASTNode, predicate: (org.intellij.markdown.ast.ASTNode) -> Boolean): org.intellij.markdown.ast.ASTNode? {
        if (predicate(node)) return node
        return node.children.firstNotNullOfOrNull { findNode(it, predicate) }
    }
}
