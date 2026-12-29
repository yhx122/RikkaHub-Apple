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
    fun normalizesCommonFenceAliasesForSyntaxHighlighting() {
        assertEquals("javascript", syntaxHighlightLanguage(" js "))
        assertEquals("typescript", syntaxHighlightLanguage("TS"))
        assertEquals("python", syntaxHighlightLanguage("py"))
        assertEquals("shell", syntaxHighlightLanguage("bash"))
        assertEquals("cpp", syntaxHighlightLanguage("c++"))
        assertEquals(null, syntaxHighlightLanguage("objective-c"))
    }

    @Test
    fun indentedOrUnlabeledCodeUsesGenericAccessibleCopyDescription() {
        assertEquals("复制代码", codeBlockCopyAccessibilityDescription(null, copied = false))
    }

    @Test
    fun longCodeCanBePreviewedAndExpandedWithoutChangingClipboardPayload() {
        val source = (1..(CODE_BLOCK_COLLAPSED_LINE_COUNT + 2)).joinToString("\n") { "line $it" }
        val preview = codeBlockPreviewContent(source, expanded = false)

        assertEquals((1..CODE_BLOCK_COLLAPSED_LINE_COUNT).joinToString("\n") { "line $it" }, preview)
        assertEquals(source, codeBlockPreviewContent(source, expanded = true))
        assertEquals(source, codeBlockClipboardText(source))
        assertEquals("展开剩余 2 行", codeBlockExpandLabel(expanded = false, remainingLines = 2))
        assertEquals("收起代码", codeBlockExpandLabel(expanded = true, remainingLines = 2))
        assertEquals("代码已折叠，当前显示 16 行，剩余 2 行", codeBlockExpandStateDescription(source, expanded = false))
        assertEquals("代码已展开，共 18 行", codeBlockExpandStateDescription(source, expanded = true))
    }

    @Test
    fun shortCodeIsNeverTruncatedOrGivenAnExpandAction() {
        val source = "first\nsecond"
        assertEquals(source, codeBlockPreviewContent(source, expanded = false))
        assertEquals(false, codeBlockCanCollapse(source))
    }

    private fun findNode(node: org.intellij.markdown.ast.ASTNode, predicate: (org.intellij.markdown.ast.ASTNode) -> Boolean): org.intellij.markdown.ast.ASTNode? {
        if (predicate(node)) return node
        return node.children.firstNotNullOfOrNull { findNode(it, predicate) }
    }
}
