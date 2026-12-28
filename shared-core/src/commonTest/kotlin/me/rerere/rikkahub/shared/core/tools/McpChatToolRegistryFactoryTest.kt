package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalog
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigJsonDecoder
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class McpChatToolRegistryFactoryTest {
    @Test
    fun selectsOnlyEnabledAssistantServersAndKeepsAliasesUnique() = runTest {
        val listedServers = mutableListOf<String>()
        val catalog = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"enabled","url":"https://mcp.example/enabled","commonOptions":{"enable":true,"name":"Enabled"}},{"type":"sse","id":"disabled","url":"https://mcp.example/disabled","commonOptions":{"enable":false,"name":"Disabled"}}]""",
        ).records.let(::AndroidMcpServerCatalog)
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String): List<McpRemoteTool> {
                    listedServers += serverId
                    return listOf(McpRemoteTool("lookup", inputSchemaJson = "{\"type\":\"object\"}", requiresApproval = true))
                }
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject) = McpRemoteToolResult(emptyList())
            },
            authorization = McpToolAuthorization { _, _, _ -> false },
        )
        val base = RegisteredFunctionTool(OpenAiToolDefinition("mcp_0", "Existing base tool", "{\"type\":\"object\"}")) {
            buildJsonObject { put("ok", true) }
        }

        val registry = McpChatToolRegistryFactory(adapter).createRegistry(catalog, setOf("enabled", "disabled"), listOf(base))

        assertEquals(listOf("enabled"), listedServers)
        assertEquals(listOf("mcp_0", "mcp_1"), registry.definitions.map(OpenAiToolDefinition::name))
        assertTrue(registry.execute(ChatPart.Tool("base", "mcp_0", "{}")) is ToolExecutionResult.Success)
    }

    @Test
    fun approvalCallbackControlsRemoteExecution() = runTest {
        var approvalGranted = false
        var approvalRequested = false
        var remoteCalls = 0
        val catalog = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"server","url":"https://mcp.example/sse","commonOptions":{"enable":true,"name":"Server"}}]""",
        ).records.let(::AndroidMcpServerCatalog)
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(
                    McpRemoteTool("write", inputSchemaJson = "{\"type\":\"object\"}", requiresApproval = true),
                )
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult {
                    remoteCalls++
                    return McpRemoteToolResult(emptyList())
                }
            },
            authorization = McpToolAuthorization { _, _, requiresApproval ->
                approvalRequested = requiresApproval
                approvalGranted
            },
        )
        val registry = McpChatToolRegistryFactory(adapter).createRegistry(catalog, setOf("server"))

        val deniedCall = ChatPart.Tool("denied", "mcp_0", "{}")
        val deniedPlan = registry.prepare(deniedCall)
        assertTrue(deniedPlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(deniedPlan) is ToolExecutionResult.AwaitingApproval)
        assertEquals(0, remoteCalls)
        val denied = registry.execute(deniedPlan, approved = true) as ToolExecutionResult.Success
        assertTrue(approvalRequested)
        assertTrue(denied.outputJson.contains("Tool permission was denied"))
        assertEquals(0, remoteCalls)

        approvalGranted = true
        val approvedCall = ChatPart.Tool("approved", "mcp_0", "{}")
        assertTrue(registry.execute(registry.prepare(approvedCall), approved = true) is ToolExecutionResult.Success)
        assertEquals(1, remoteCalls)
    }
}
