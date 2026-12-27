package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
