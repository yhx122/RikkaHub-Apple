package me.rerere.rikkahub.shared.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals

class McpResourceBoundaryTest {
    @Test
    fun rasterDataUriRequiresBoundedValidBase64AndPassiveImageMimeType() {
        assertEquals(
            "data:image/png;base64,AAECAw==",
            McpRemoteResourceContent(
                uri = "file:///image.png",
                mimeType = "image/png",
                hasBlob = true,
                blobBase64 = "AAECAw==",
            ).rasterImageDataUri(),
        )
        assertEquals(null, McpRemoteResourceContent("file:///image.svg", "image/svg+xml", hasBlob = true, blobBase64 = "PHN2Zz4=").rasterImageDataUri())
        assertEquals(null, McpRemoteResourceContent("file:///image.png", "image/png", hasBlob = true, blobBase64 = "bad!").rasterImageDataUri())
        assertEquals(null, McpRemoteResourceContent("file:///large.png", "image/png", hasBlob = true, blobTooLarge = true).rasterImageDataUri())
        assertEquals(
            null,
            McpRemoteResourceContent(
                uri = "file:///too-large.png",
                mimeType = "image/png",
                hasBlob = true,
                blobBase64 = "A".repeat(MAX_MCP_RESOURCE_BLOB_BASE64_CHARACTERS + 4),
            ).rasterImageDataUri(),
        )
    }
}
