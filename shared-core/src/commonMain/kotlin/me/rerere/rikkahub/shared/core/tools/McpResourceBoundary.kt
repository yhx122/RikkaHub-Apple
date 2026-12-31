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
)

interface McpResourceBoundary {
    suspend fun listResources(serverId: String): List<McpRemoteResource>
    suspend fun listResourceTemplates(serverId: String): List<McpRemoteResourceTemplate>
    suspend fun readResource(serverId: String, uri: String): List<McpRemoteResourceContent>
}
