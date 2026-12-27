package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

class GfmTaskCheckboxStateTest {
    @Test
    fun readsCheckedAndUncheckedGfmMarkersAsReadOnlyStates() {
        val source = "- [x] Finished\n- [ ] Pending\n- Plain item"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val checkboxNodes = findCheckboxNodes(root)

        assertEquals(2, checkboxNodes.size)
        assertEquals(true, markdownTaskCheckboxState(source, checkboxNodes[0]))
        assertEquals(false, markdownTaskCheckboxState(source, checkboxNodes[1]))
        assertEquals("任务已完成，只读", taskCheckboxStateDescription(true))
        assertEquals("任务未完成，只读", taskCheckboxStateDescription(false))
    }

    private fun findCheckboxNodes(node: org.intellij.markdown.ast.ASTNode): List<org.intellij.markdown.ast.ASTNode> =
        buildList {
            if (node.type == GFMTokenTypes.CHECK_BOX) add(node)
            node.children.forEach { addAll(findCheckboxNodes(it)) }
        }
}
