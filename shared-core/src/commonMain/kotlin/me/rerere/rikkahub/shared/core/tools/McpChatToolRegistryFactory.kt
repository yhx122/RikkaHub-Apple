package me.rerere.rikkahub.shared.core.tools

import kotlinx.serialization.json.Json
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
        val mcpTools = adapter.createTools(
            serverIds = selectedEnabledServerIds,
            reservedNames = baseTools.mapTo(mutableSetOf()) { it.definition.name },
        )
        return FunctionToolRegistry(baseTools + mcpTools, json)
    }
}
