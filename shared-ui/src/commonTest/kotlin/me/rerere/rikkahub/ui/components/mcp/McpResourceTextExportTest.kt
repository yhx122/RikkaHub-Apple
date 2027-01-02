package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.tools.McpRemoteResourceContent
import me.rerere.rikkahub.shared.core.chat.ChatPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class McpResourceTextExportTest {
    @Test
    fun readableResourceTextIsAvailableForDraftInsertion() {
        val draft = mcpResourceTextForDraft(
            listOf(McpRemoteResourceContent("file:///guide", text = "Use this context")),
        )

        assertEquals("Use this context", draft)
    }

    @Test
    fun joinsTextBlocksAndOmitsBinaryOnlyBlocks() {
        val contents = listOf(
            McpRemoteResourceContent("file:///guide", text = "First section"),
            McpRemoteResourceContent("file:///guide", mimeType = "image/png", hasBlob = true),
            McpRemoteResourceContent("file:///guide", text = "Second section"),
        )

        assertEquals("First section\n\nSecond section", mcpResourceTextForDraft(contents))
    }

    @Test
    fun emptyTextProducesNoClipboardValueAndLargeTextIsBounded() {
        assertEquals(null, mcpResourceTextForDraft(listOf(McpRemoteResourceContent("file:///image", hasBlob = true))))
        assertEquals("abc\n…（复制内容已截断）", mcpResourceTextForDraft(
            listOf(McpRemoteResourceContent("file:///large", text = "abcdefghijklmnopqrstuvwxyz")),
            maxCharacters = 14,
        ))
        assertFailsWith<IllegalArgumentException> {
            mcpResourceTextForDraft(emptyList(), maxCharacters = 0)
        }
        val defaultBounded = mcpResourceTextForDraft(
            listOf(McpRemoteResourceContent("file:///large", text = "x".repeat(64 * 1024 + 10))),
        )
        assertEquals(64 * 1024, defaultBounded!!.length)
    }

    @Test
    fun knownUrisCanBeReadWithoutCatalogEntryButUnexpandedTemplatesCannot() {
        assertEquals(true, canReadMcpResourceUri("db:///records/42", loading = false, templateSelected = false))
        assertEquals(false, canReadMcpResourceUri("  ", loading = false, templateSelected = false))
        assertEquals(false, canReadMcpResourceUri("file:///{name}", loading = false, templateSelected = true))
        assertEquals(true, canReadMcpResourceUri("file:///report.md", loading = false, templateSelected = true))
        assertEquals(false, canReadMcpResourceUri("db:///records/42", loading = true, templateSelected = false))
    }

    @Test
    fun resourceImagesBecomeChatAttachmentsOnlyWhenChatPreviewSupportsThem() {
        assertEquals(
            ChatPart.Image("data:image/png;base64,iVBORw0KGgo=", "image/png"),
            mcpResourceImageForChat(McpRemoteResourceContent(
                uri = "mcp://image",
                mimeType = "image/png",
                hasBlob = true,
                blobBase64 = "iVBORw0KGgo=",
            )),
        )
        assertEquals(null, mcpResourceImageForChat(McpRemoteResourceContent(
            uri = "mcp://active-svg",
            mimeType = "image/svg+xml",
            hasBlob = true,
            blobBase64 = "PHN2Zz4=",
        )))
        assertEquals(null, mcpResourceImageForChat(McpRemoteResourceContent(
            uri = "mcp://too-large",
            mimeType = "image/png",
            hasBlob = true,
            blobTooLarge = true,
        )))
    }

}
