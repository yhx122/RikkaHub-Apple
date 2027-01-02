package me.rerere.rikkahub.shared.core.tools

/** A resource exposed by a connected MCP server. Resource URIs are opaque identifiers. */
data class McpRemoteResource(
    val uri: String,
    val name: String,
    val description: String = "",
    val mimeType: String? = null,
)

/** URI template descriptor exposed by a connected MCP server. Templates stay opaque identifiers. */
data class McpRemoteResourceTemplate(
    val uriTemplate: String,
    val name: String,
    val description: String = "",
    val mimeType: String? = null,
)

/** Text and binary presence are reported separately; binary payloads stay inside the boundary. */
data class McpRemoteResourceContent(
    val uri: String,
    val mimeType: String? = null,
    val text: String? = null,
    val hasBlob: Boolean = false,
    /** Bounded base64 payload for small binary resources; never populated above the boundary limit. */
    val blobBase64: String? = null,
    /** True when a blob existed but exceeded the safe UI export bound. */
    val blobTooLarge: Boolean = false,
)

/** Builds a bounded clipboard URI only for passive raster image types, never active SVG content. */
fun McpRemoteResourceContent.rasterImageDataUri(): String? {
    val safeMimeType = mimeType?.lowercase()?.takeIf {
        it in setOf("image/png", "image/jpeg", "image/gif", "image/webp", "image/avif", "image/bmp")
    } ?: return null
    val base64 = blobBase64 ?: return null
    if (blobTooLarge || base64.isEmpty() || base64.length > MAX_MCP_RESOURCE_BLOB_BASE64_CHARACTERS || base64.length % 4 != 0) return null
    var paddingStarted = false
    var paddingCount = 0
    for (character in base64) {
        if (character == '=') {
            paddingStarted = true
            paddingCount++
            if (paddingCount > 2) return null
        } else if (paddingStarted || !character.isBase64Character()) {
            return null
        }
    }
    return "data:$safeMimeType;base64,$base64"
}

private fun Char.isBase64Character(): Boolean =
    this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' || this == '+' || this == '/'

interface McpResourceBoundary {
    suspend fun listResources(serverId: String): List<McpRemoteResource>
    suspend fun listResourceTemplates(serverId: String): List<McpRemoteResourceTemplate>
    suspend fun readResource(serverId: String, uri: String): List<McpRemoteResourceContent>
}
