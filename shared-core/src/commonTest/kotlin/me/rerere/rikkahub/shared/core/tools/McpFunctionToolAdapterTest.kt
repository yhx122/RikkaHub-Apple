package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpFunctionToolAdapterTest {
    @Test
    fun offlineServerDoesNotHideToolsFromOtherSelectedMcpServers() = runTest {
        var routedServer: String? = null
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String): List<McpRemoteTool> {
                    if (serverId == "offline") error("server unavailable")
                    return listOf(McpRemoteTool("lookup", inputSchemaJson = "{}"))
                }

                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult {
                    routedServer = serverId
                    return McpRemoteToolResult(emptyList())
                }
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        )

        val registry = adapter.createRegistry(listOf("offline", "online"))
        assertEquals(listOf("mcp_0"), registry.definitions.map { it.name })
        val call = ChatPart.Tool("available", "mcp_0", "{}")
        assertTrue(registry.execute(registry.prepare(call), approved = true) is ToolExecutionResult.Success)
        assertEquals("online", routedServer)
    }

    @Test
    fun mcpToolDiscoveryPropagatesCoroutineCancellation() = runTest {
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String): List<McpRemoteTool> = throw CancellationException("cancelled")
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject) = McpRemoteToolResult(emptyList())
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        )

        kotlin.test.assertFailsWith<CancellationException> { adapter.createRegistry(listOf("server")) }
    }

    @Test
    fun failedServerDiscoveryReportsUnavailableServerAndKeepsOtherTools() = runTest {
        val unavailable = mutableListOf<String>()
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String): List<McpRemoteTool> {
                    if (serverId == "offline") error("private response body must not escape")
                    return listOf(McpRemoteTool("lookup", inputSchemaJson = "{}"))
                }

                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject) =
                    McpRemoteToolResult(emptyList())
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
            onDiscoveryFailure = { unavailable += it },
        )

        val registry = adapter.createRegistry(listOf("offline", "online"))

        assertEquals(listOf("offline"), unavailable)
        assertEquals(listOf("mcp_0"), registry.definitions.map { it.name })
    }

    @Test
    fun approvedRemoteCallStillPropagatesCoroutineCancellation() = runTest {
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(
                    McpRemoteTool("lookup", inputSchemaJson = "{}", requiresApproval = true),
                )
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult =
                    throw CancellationException("cancelled")
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        )

        val registry = adapter.createRegistry(listOf("server"))
        val call = ChatPart.Tool("cancelled-call", "mcp_0", "{}")
        val plan = registry.prepare(call)
        assertTrue(plan is ToolExecutionPlan.RequiresApproval)

        kotlin.test.assertFailsWith<CancellationException> { registry.execute(plan, approved = true) }
    }

    @Test
    fun listsEnabledToolsAndRoutesArgumentsToStatefulSession() = runTest {
        var routedServer = ""
        var routedName = ""
        var routedArgs: JsonObject? = null
        var authorizedWithApproval = false
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(
                    McpRemoteTool("disabled", inputSchemaJson = "{}", enabled = false),
                    McpRemoteTool(
                        "search",
                        "Search records",
                        """{"type":"object","properties":{"query":{"${'$'}ref":"#/${'$'}defs/Query"}},"required":["query"],"${'$'}defs":{"Query":{"type":"string","minLength":1}}}""",
                        requiresApproval = true,
                    ),
                )

                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult {
                    routedServer = serverId
                    routedName = toolName
                    routedArgs = arguments
                    return McpRemoteToolResult(listOf(Json.parseToJsonElement("""{"type":"text","text":"done"}""").jsonObject))
                }
            },
            authorization = McpToolAuthorization { serverId, toolName, requiresApproval ->
                authorizedWithApproval = serverId == "server-a" && toolName == "search" && requiresApproval
                true
            },
        )

        val registry = adapter.createRegistry(listOf("server-a"))
        assertEquals(listOf("mcp_0"), registry.definitions.map { it.name })
        val schema = registry.definitions.single().parametersJson
        assertFalse(schema.contains("\$ref"))
        assertFalse(schema.contains("\$defs"))
        assertTrue(schema.contains("minLength"))
        val firstCall = ChatPart.Tool("call-1", "mcp_0", """{"query":"hello"}""")
        val result = registry.execute(registry.prepare(firstCall), approved = true)
        assertTrue(result is ToolExecutionResult.Success)
        assertEquals("server-a", routedServer)
        assertEquals("search", routedName)
        assertEquals("hello", routedArgs?.get("query")?.jsonPrimitive?.content)
        assertTrue(authorizedWithApproval)
        assertTrue((result as ToolExecutionResult.Success).outputJson.contains("\"text\":\"done\""))
    }

    @Test
    fun deniedPermissionProducesMcpErrorWithoutCallingRemoteTool() = runTest {
        var calls = 0
        val registry = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(
                    McpRemoteTool("delete-record", inputSchemaJson = "{\"type\":\"object\"}", requiresApproval = true),
                )

                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult {
                    calls++
                    return McpRemoteToolResult(emptyList())
                }
            },
            authorization = McpToolAuthorization { _, _, _ -> false },
        ).createRegistry(listOf("server-a"))

        val call = ChatPart.Tool("call-2", "mcp_0", "{}")
        val result = registry.execute(registry.prepare(call), approved = true) as ToolExecutionResult.Success
        assertEquals(0, calls)
        assertTrue(result.outputJson.contains("\"isError\":true"))
        assertTrue(result.outputJson.contains("Tool permission was denied"))
    }

    @Test
    fun serverErrorResultIsPreservedAndThrownFailureIsSanitized() = runTest {
        var failCall = false
        val registry = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(McpRemoteTool("lookup", inputSchemaJson = "{}"))
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult {
                    if (failCall) error("token and server body must not escape")
                    return McpRemoteToolResult(emptyList(), isError = true)
                }
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        ).createRegistry(listOf("server-a"))

        val serverErrorCall = ChatPart.Tool("call-3", "mcp_0", "{}")
        val serverError = (registry.execute(registry.prepare(serverErrorCall), approved = true) as ToolExecutionResult.Success).outputJson
        assertTrue(serverError.contains("\"isError\":true"))
        failCall = true
        val failedCall = ChatPart.Tool("call-4", "mcp_0", "{}")
        val failed = (registry.execute(registry.prepare(failedCall), approved = true) as ToolExecutionResult.Success).outputJson
        assertTrue(failed.contains("MCP tool call failed"))
        assertFalse(failed.contains("token and server body"))
    }

    @Test
    fun structuredContentAndErrorFlagArePreservedForProviderToolResult() = runTest {
        val registry = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(McpRemoteTool("lookup", inputSchemaJson = "{}"))
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject) = McpRemoteToolResult(
                    content = listOf(buildJsonObject {
                        put("type", "image")
                        put("mimeType", "image/png")
                        put("data", "AAECAw==")
                    }),
                    isError = true,
                    structuredContent = Json.parseToJsonElement("""{"code":"not_found","retryable":false}""").jsonObject,
                )
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        ).createRegistry(listOf("server-a"))

        val result = registry.execute(registry.prepare(ChatPart.Tool("structured-call", "mcp_0", "{}")), approved = true)
            as ToolExecutionResult.Success
        val payload = Json.parseToJsonElement(result.outputJson).jsonObject
        assertEquals("true", payload.getValue("isError").jsonPrimitive.content)
        assertEquals("AAECAw==", payload.getValue("content").jsonArray.single().jsonObject.getValue("data").jsonPrimitive.content)
        assertEquals(null, payload["resultTruncated"])
        assertEquals("not_found", payload.getValue("structuredContent").jsonObject.getValue("code").jsonPrimitive.content)
        assertEquals("false", payload.getValue("structuredContent").jsonObject.getValue("retryable").jsonPrimitive.content)
    }

    @Test
    fun oversizedImageToolResultKeepsTextAndStructuredDataWithExplicitTruncation() = runTest {
        val registry = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(McpRemoteTool("lookup", inputSchemaJson = "{}"))
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject) = McpRemoteToolResult(
                    content = listOf(
                        buildJsonObject { put("type", "text"); put("text", "Found one image") },
                        buildJsonObject {
                            put("type", "image")
                            put("mimeType", "image/png")
                            put("data", "A".repeat(MAX_TOOL_RESULT_CHARS + 1))
                        },
                    ),
                    structuredContent = Json.parseToJsonElement("""{"count":1}""").jsonObject,
                )
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        ).createRegistry(listOf("server-a"))

        val result = registry.execute(registry.prepare(ChatPart.Tool("image-call", "mcp_0", "{}")), approved = true)
            as ToolExecutionResult.Success
        val payload = Json.parseToJsonElement(result.outputJson).jsonObject
        val content = payload.getValue("content").jsonArray

        assertEquals("true", payload.getValue("resultTruncated").jsonPrimitive.content)
        assertEquals("Found one image", content.first().jsonObject.getValue("text").jsonPrimitive.content)
        assertTrue(content.last().jsonObject.getValue("text").jsonPrimitive.content.contains("image/png"))
        assertEquals("1", payload.getValue("structuredContent").jsonObject.getValue("count").jsonPrimitive.content)
        assertTrue(result.outputJson.length <= MAX_TOOL_RESULT_CHARS)
    }

    @Test
    fun skipsMalformedRemoteToolsAndKeepsValidToolsAvailable() = runTest {
        val adapter = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(
                    McpRemoteTool("", inputSchemaJson = "{}"),
                    McpRemoteTool("invalid-schema", inputSchemaJson = "not-json"),
                    McpRemoteTool("valid", inputSchemaJson = "{\"type\":\"object\"}"),
                )

                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject) = McpRemoteToolResult(emptyList())
            },
            authorization = McpToolAuthorization { _, _, _ -> true },
        )

        assertEquals(listOf("mcp_0"), adapter.createRegistry(listOf("server-a")).definitions.map { it.name })
    }

    @Test
    fun everyRemoteMcpCallWaitsForOuterChatApprovalBeforeAuthorizationOrExecution() = runTest {
        var authorizationChecks = 0
        var remoteCalls = 0
        val registry = McpFunctionToolAdapter(
            session = object : McpSessionBoundary {
                override suspend fun listTools(serverId: String) = listOf(
                    McpRemoteTool("read-public-data", inputSchemaJson = "{}", requiresApproval = true),
                )
                override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult {
                    remoteCalls++
                    return McpRemoteToolResult(emptyList())
                }
            },
            authorization = McpToolAuthorization { _, _, _ ->
                authorizationChecks++
                true
            },
        ).createRegistry(listOf("server-a"))
        val call = ChatPart.Tool("approval-call", "mcp_0", "{}")
        val plan = registry.prepare(call)

        assertTrue(plan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(plan) is ToolExecutionResult.AwaitingApproval)
        assertEquals(0, authorizationChecks)
        assertEquals(0, remoteCalls)

        assertTrue(registry.execute(plan, approved = true) is ToolExecutionResult.Success)
        assertEquals(1, authorizationChecks)
        assertEquals(1, remoteCalls)
    }
}
