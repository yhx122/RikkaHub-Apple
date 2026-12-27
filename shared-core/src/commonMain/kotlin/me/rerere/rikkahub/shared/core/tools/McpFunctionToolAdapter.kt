package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition

/** A server tool returned by an already connected, platform-owned MCP session. */
data class McpRemoteTool(
    val name: String,
    val description: String = "",
    val inputSchemaJson: String,
    val enabled: Boolean = true,
    val requiresApproval: Boolean = false,
)

/** MCP content is kept opaque so text, image, resource, and future content blocks survive the bridge. */
data class McpRemoteToolResult(
    val content: List<JsonObject>,
    val isError: Boolean = false,
)

/** Platform boundary for an authenticated, stateful MCP session. */
interface McpSessionBoundary {
    suspend fun listTools(serverId: String): List<McpRemoteTool>
    suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult
}

/** Implementations may show a platform approval prompt; this adapter never grants permission itself. */
fun interface McpToolAuthorization {
    suspend fun authorize(serverId: String, toolName: String, requiresApproval: Boolean): Boolean
}

/** Snapshots connected MCP tools into the existing allowlisted function registry. */
class McpFunctionToolAdapter(
    private val session: McpSessionBoundary,
    private val authorization: McpToolAuthorization,
    private val json: Json = Json,
) {
    suspend fun createRegistry(serverIds: List<String>): FunctionToolRegistry {
        val registered = mutableListOf<RegisteredFunctionTool>()
        serverIds.distinct().forEach { serverId ->
            require(serverId.isNotBlank()) { "MCP server ID is required" }
            session.listTools(serverId).filter(McpRemoteTool::enabled).forEach { remote ->
                require(remote.name.isNotBlank()) { "MCP tool name is required" }
                val schema = runCatching { json.parseToJsonElement(remote.inputSchemaJson).jsonObject }
                    .getOrElse { throw IllegalArgumentException("MCP tool schema is invalid") }
                val alias = "mcp_${registered.size}"
                registered += RegisteredFunctionTool(
                    definition = OpenAiToolDefinition(alias, remote.description, json.encodeToString(JsonObject.serializer(), schema)),
                ) { arguments ->
                    val result = try {
                        if (!authorization.authorize(serverId, remote.name, remote.requiresApproval)) {
                            McpRemoteToolResult(
                                content = listOf(buildJsonObject { put("type", "text"); put("text", "Tool permission was denied") }),
                                isError = true,
                            )
                        } else {
                            session.callTool(serverId, remote.name, arguments)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        McpRemoteToolResult(
                            content = listOf(buildJsonObject { put("type", "text"); put("text", "MCP tool call failed") }),
                            isError = true,
                        )
                    }
                    buildJsonObject {
                        put("isError", result.isError)
                        put("content", buildJsonArray { result.content.forEach { add(it) } })
                    }
                }
            }
        }
        return FunctionToolRegistry(registered, json)
    }
}
