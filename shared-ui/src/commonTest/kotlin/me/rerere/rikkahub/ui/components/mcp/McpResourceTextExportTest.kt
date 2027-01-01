package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class McpResourceTextExportTest {
    @Test
    fun joinsTextBlocksAndOmitsBinaryOnlyBlocks() {
        val contents = listOf(
            McpRemoteResourceContent("file:///guide", text = "First section"),
            McpRemoteResourceContent("file:///guide", mimeType = "image/png", hasBlob = true),
            McpRemoteResourceContent("file:///guide", text = "Second section"),
        )

        assertEquals("First section\n\nSecond section", mcpResourceTextForClipboard(contents))
    }

    @Test
    fun emptyTextProducesNoClipboardValueAndLargeTextIsBounded() {
        assertEquals(null, mcpResourceTextForClipboard(listOf(McpRemoteResourceContent("file:///image", hasBlob = true))))
        assertEquals("abc\n…（复制内容已截断）", mcpResourceTextForClipboard(
            listOf(McpRemoteResourceContent("file:///large", text = "abcdefghijklmnopqrstuvwxyz")),
            maxCharacters = 14,
        ))
        assertFailsWith<IllegalArgumentException> {
            mcpResourceTextForClipboard(emptyList(), maxCharacters = 0)
        }
    }
}
