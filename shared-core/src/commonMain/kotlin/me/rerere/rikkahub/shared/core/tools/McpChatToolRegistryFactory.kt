package me.rerere.rikkahub.shared.core.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalog

/** Builds one allowlist for a chat from base tools and the enabled servers selected by its assistant. */
class McpChatToolRegistryFactory(
    private val adapter: McpFunctionToolAdapter,
    private val json: Json = Json,
) {
    suspend fun createRegistry(
        catalog: AndroidMcpServerCatalog,
        assistantServerIds: Set<String>,
        baseTools: List<RegisteredFunctionTool> = emptyList(),
    ): FunctionToolRegistry {
        val selectedEnabledServerIds = catalog.servers
            .asSequence()
            .filter { it.enabled && it.id in assistantServerIds }
            .map { it.id }
            .toList()
        val policiesByServer = catalog.servers
            .asSequence()
            .filter { it.enabled && it.id in assistantServerIds }
            .associate { server ->
                server.id to server.tools.mapNotNull { tool ->
                    val name = (tool["name"] as? JsonPrimitive)
                        ?.takeIf(JsonPrimitive::isString)
                        ?.contentOrNull
                        ?.takeIf(String::isNotBlank)
                        ?: return@mapNotNull null
                    name to McpRemoteToolPolicy(
                        enabled = (tool["enable"] as? JsonPrimitive)?.booleanOrNull,
                        requiresApproval = (tool["needsApproval"] as? JsonPrimitive)?.booleanOrNull,
                    )
                }.toMap()
            }
        val mcpTools = adapter.createTools(
            serverIds = selectedEnabledServerIds,
            reservedNames = baseTools.mapTo(mutableSetOf()) { it.definition.name },
            toolPoliciesByServer = policiesByServer,
        )
        return FunctionToolRegistry(baseTools + mcpTools, json)
    }
}
