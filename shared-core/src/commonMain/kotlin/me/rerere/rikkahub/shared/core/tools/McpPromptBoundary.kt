package me.rerere.rikkahub.shared.core.tools

import kotlinx.serialization.json.JsonObject

data class McpPromptArgument(
    val name: String,
    val description: String = "",
    val required: Boolean = false,
)

data class McpRemotePrompt(
    val name: String,
    val description: String = "",
    val arguments: List<McpPromptArgument> = emptyList(),
)

/** Keeps MCP prompt messages opaque so all supported content blocks survive the boundary. */
data class McpRemotePromptResult(
    val description: String? = null,
    val messages: List<JsonObject>,
)

/** Prompt discovery and rendering contract for an authenticated MCP server session. */
interface McpPromptBoundary {
    suspend fun listPrompts(serverId: String): List<McpRemotePrompt>

    suspend fun getPrompt(
        serverId: String,
        promptName: String,
        arguments: JsonObject = JsonObject(emptyMap()),
    ): McpRemotePromptResult
}
