package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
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

/** Optional per-server policy restored from Android's persisted MCP tool settings. */
data class McpRemoteToolPolicy(
    val enabled: Boolean? = null,
    val requiresApproval: Boolean? = null,
)

/** MCP content is kept opaque so text, image, resource, and future content blocks survive the bridge. */
data class McpRemoteToolResult(
    val content: List<JsonObject>,
    val isError: Boolean = false,
    val structuredContent: JsonObject? = null,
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
    private val onDiscoveryFailure: suspend (serverId: String) -> Unit = {},
) {
    suspend fun createRegistry(serverIds: List<String>): FunctionToolRegistry =
        FunctionToolRegistry(createTools(serverIds), json)

    suspend fun createTools(
        serverIds: List<String>,
        reservedNames: Set<String> = emptySet(),
        toolPoliciesByServer: Map<String, Map<String, McpRemoteToolPolicy>> = emptyMap(),
    ): List<RegisteredFunctionTool> {
        val registered = mutableListOf<RegisteredFunctionTool>()
        val usedNames = reservedNames.toMutableSet()
        serverIds.distinct().forEach { serverId ->
            require(serverId.isNotBlank()) { "MCP server ID is required" }
            val remoteTools = try {
                session.listTools(serverId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // One offline server must not hide tools from the other selected MCP servers,
                // but the caller still needs a visible signal that this server's tools are absent.
                try {
                    onDiscoveryFailure(serverId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Discovery reporting must not take down the other servers' tools.
                }
                emptyList()
            }
            remoteTools.forEach remoteTool@{ remote ->
                val policy = toolPoliciesByServer[serverId]?.get(remote.name)
                if (!remote.enabled || policy?.enabled == false) return@remoteTool
                if (remote.name.isBlank()) return@remoteTool
                val sourceSchema = runCatching { json.parseToJsonElement(remote.inputSchemaJson).jsonObject }
                    .getOrNull() ?: return@remoteTool
                val schema = inlineMcpSchema(sourceSchema)
                var aliasIndex = registered.size
                var alias = "mcp_$aliasIndex"
                while (alias in usedNames) alias = "mcp_${++aliasIndex}"
                usedNames += alias
                registered += RegisteredFunctionTool(
                    definition = OpenAiToolDefinition(alias, remote.description, json.encodeToString(JsonObject.serializer(), schema)),
                    // Persisted Android settings override the remote default. Newly discovered
                    // tools retain their server-provided approval policy.
                    requiresApproval = { policy?.requiresApproval ?: remote.requiresApproval },
                ) { arguments ->
                    val result = try {
                        if (!authorization.authorize(serverId, remote.name, policy?.requiresApproval ?: remote.requiresApproval)) {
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
                    result.toChatToolPayload(json)
                }
            }
        }
        return registered
    }
}

/** Keeps MCP image results explicit when the chat registry's smaller output cap would drop them. */
private fun McpRemoteToolResult.toChatToolPayload(json: Json): JsonObject {
    fun payload(content: List<JsonObject>, truncated: Boolean, includeStructured: Boolean = true) = buildJsonObject {
        put("isError", isError)
        if (truncated) put("resultTruncated", true)
        put("content", buildJsonArray { content.forEach { add(it) } })
        if (includeStructured) structuredContent?.let { put("structuredContent", it) }
    }

    val original = payload(content, truncated = false)
    if (json.encodeToString(JsonObject.serializer(), original).length <= MAX_TOOL_RESULT_CHARS) return original

    val imageContent = content.filter { it["type"] == JsonPrimitive("image") }
    if (imageContent.isEmpty()) return original

    val safeContent = content.map { item ->
        if (item["type"] != JsonPrimitive("image")) item
        else {
            val mimeType = (item["mimeType"] as? JsonPrimitive)?.content?.take(80)
            buildJsonObject {
                put("type", "text")
                put(
                    "text",
                    "MCP image payload omitted because the tool result exceeded the chat size limit" +
                        (mimeType?.let { " (mimeType=$it)" } ?: ""),
                )
            }
        }
    }
    val withImageNotice = payload(safeContent, truncated = true)
    if (json.encodeToString(JsonObject.serializer(), withImageNotice).length <= MAX_TOOL_RESULT_CHARS) return withImageNotice

    val compactText = buildJsonObject {
        put("type", "text")
        put("text", "MCP tool result exceeded the chat size limit; large content and image payloads were omitted")
    }
    val compactStructured = structuredContent?.takeIf {
        json.encodeToString(JsonObject.serializer(), it).length <= MAX_TOOL_RESULT_CHARS / 4
    }
    return buildJsonObject {
        put("isError", isError)
        put("resultTruncated", true)
        put("content", buildJsonArray { add(compactText) })
        compactStructured?.let { put("structuredContent", it) }
    }
}

private const val MCP_SCHEMA_REF = "\$ref"

private val MCP_SCHEMA_CHILD_KEYS = setOf(
    "items", "prefixItems", "additionalItems", "unevaluatedItems", "contains",
    "additionalProperties", "unevaluatedProperties", "propertyNames", "allOf", "anyOf", "oneOf", "not",
    "if", "then", "else", "contentSchema",
)

private val MCP_SCHEMA_MAP_KEYS = setOf("properties", "patternProperties", "dependentSchemas", "\$defs", "definitions")

/** Expands local JSON Pointer refs like Android `McpToolSchema.toSchema()` before provider routing. */
private fun inlineMcpSchema(root: JsonObject): JsonObject {
    val expanded = inlineMcpSchemaObject(root, root, emptySet())
    return JsonObject(expanded.filterKeys { it != "\$defs" && it != "definitions" })
}

private fun inlineMcpSchemaObject(schema: JsonObject, root: JsonObject, resolving: Set<String>): JsonObject {
    val ref = (schema[MCP_SCHEMA_REF] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val siblings = (if (ref != null) schema - MCP_SCHEMA_REF else schema).mapValues { (key, value) ->
        when {
            key in MCP_SCHEMA_CHILD_KEYS && value is JsonArray -> JsonArray(value.map { inlineMcpSchemaElement(it, root, resolving) })
            key in MCP_SCHEMA_CHILD_KEYS -> inlineMcpSchemaElement(value, root, resolving)
            key in MCP_SCHEMA_MAP_KEYS && value is JsonObject -> JsonObject(value.mapValues { (_, nested) -> inlineMcpSchemaElement(nested, root, resolving) })
            else -> value
        }
    }
    if (ref == null) return JsonObject(siblings)
    val target = resolveMcpPointer(root, ref) as? JsonObject
    val targetFields = when {
        target == null -> emptyMap()
        ref in resolving -> target.filterKeys { it == "type" }
        else -> inlineMcpSchemaObject(target, root, resolving + ref)
    }
    return JsonObject(targetFields + siblings)
}

private fun inlineMcpSchemaElement(element: JsonElement, root: JsonObject, resolving: Set<String>): JsonElement =
    if (element is JsonObject) inlineMcpSchemaObject(element, root, resolving) else element

private fun resolveMcpPointer(root: JsonObject, ref: String): JsonElement? {
    if (!ref.startsWith("#")) return null
    val tokens = ref.removePrefix("#").split("/").drop(1)
        .map { it.replace("~1", "/").replace("~0", "~") }
    var current: JsonElement? = root
    for (token in tokens) {
        current = when (val node = current) {
            is JsonObject -> node[token]
            is JsonArray -> token.toIntOrNull()?.takeIf { it in 0 until node.size }?.let { node[it] }
            else -> null
        }
    }
    return current
}
