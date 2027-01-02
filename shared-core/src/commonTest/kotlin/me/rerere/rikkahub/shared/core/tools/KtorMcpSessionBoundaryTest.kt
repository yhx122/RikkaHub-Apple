package me.rerere.rikkahub.shared.core.tools

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KtorMcpSessionBoundaryTest {
    @Test
    fun slowServerDoesNotBlockIndependentMcpServerRequests() = runTest {
        val slowRequestStarted = CompletableDeferred<Unit>()
        val releaseSlowRequest = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                body.contains("tools/list") && request.url.host == "slow.test" -> {
                    slowRequestStarted.complete(Unit)
                    releaseSlowRequest.await()
                    respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"slow-tool"}]}}""")
                }
                body.contains("tools/list") -> respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"fast-tool"}]}}""")
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, resolveServer = { serverId ->
            McpHttpServer("https://$serverId.test/rpc")
        })

        val slow = async { boundary.listTools("slow").single().name }
        slowRequestStarted.await()
        val fast = async { boundary.listTools("fast").single().name }

        assertEquals("fast-tool", fast.await())
        releaseSlowRequest.complete(Unit)
        assertEquals("slow-tool", slow.await())
        client.close()
    }

    @Test
    fun disconnectIsScopedToServerAndNextUseCreatesANewSession() = runTest {
        val initializations = mutableMapOf<String, Int>()
        val client = HttpClient(MockEngine { request ->
            val host = request.url.host
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializations[host] = (initializations[host] ?: 0) + 1
                    respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                }
                body.contains("notifications/initialized") -> respond("")
                body.contains("tools/list") -> {
                    val id = Json.parseToJsonElement(body).jsonObject.getValue("id")
                    respond("""{"jsonrpc":"2.0","id":$id,"result":{"tools":[]}}""")
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, resolveServer = { serverId ->
            McpHttpServer("https://$serverId.test/rpc")
        })

        boundary.listTools("first")
        boundary.listTools("second")
        boundary.disconnect("first")
        boundary.listTools("second")
        boundary.listTools("first")

        assertEquals(2, initializations["first.test"])
        assertEquals(1, initializations["second.test"])
        client.close()
    }

    @Test
    fun changedServerConfigPublishesCatalogRevisionWhenNewSessionIsReachable() = runTest {
        var config = McpHttpServer("https://old.test/rpc")
        val listedHosts = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                body.contains("tools/list") -> {
                    listedHosts += request.url.host
                    val id = Json.parseToJsonElement(body).jsonObject.getValue("id")
                    respond("""{"jsonrpc":"2.0","id":$id,"result":{"tools":[]}}""")
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, resolveServer = { config })

        boundary.listTools("server")
        val connectedRevision = boundary.toolCatalogRevision.value
        config = McpHttpServer("https://new.test/rpc")
        boundary.listTools("server")

        assertEquals(listOf("old.test", "new.test"), listedHosts)
        assertTrue(boundary.toolCatalogRevision.value > connectedRevision)
        client.close()
    }

    @Test
    fun resourceFailureAndPromptReconnectPublishToolCatalogReachabilityChanges() = runTest {
        var initializations = 0
        var failResourceList = false
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            val id = Json.parseToJsonElement(body).jsonObject["id"]
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializations++
                    respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                }
                body.contains("notifications/initialized") -> respond("")
                body.contains("tools/list") -> respond(
                    """{"jsonrpc":"2.0","id":$id,"result":{"tools":[{"name":"tool-$initializations"}]}}""",
                )
                body.contains("resources/list") && failResourceList -> respond("resource server offline", HttpStatusCode.ServiceUnavailable)
                body.contains("resources/list") -> respond("""{"jsonrpc":"2.0","id":$id,"result":{"resources":[]}}""")
                body.contains("prompts/list") -> respond("""{"jsonrpc":"2.0","id":$id,"result":{"prompts":[]}}""")
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        assertEquals("tool-1", boundary.listTools("server").single().name)
        val reachableRevision = boundary.toolCatalogRevision.value
        failResourceList = true
        assertFailsWith<McpProtocolException> { boundary.listResources("server") }
        val disconnectedRevision = boundary.toolCatalogRevision.value
        assertTrue(disconnectedRevision > reachableRevision)

        failResourceList = false
        assertTrue(boundary.listPrompts("server").isEmpty())
        val reconnectedRevision = boundary.toolCatalogRevision.value
        assertTrue(reconnectedRevision > disconnectedRevision)
        assertEquals("tool-2", boundary.listTools("server").single().name)
        assertEquals(2, initializations)
        client.close()
    }

    @Test
    fun removingReachableServerPublishesUnreachableRevisionAndCanReconnectWhenRestored() = runTest {
        var config: McpHttpServer? = McpHttpServer("https://mcp.test/rpc")
        var initializations = 0
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            val id = Json.parseToJsonElement(body).jsonObject["id"]
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializations++
                    respond("""{"jsonrpc":"2.0","id":$id,"result":{}}""")
                }
                body.contains("notifications/initialized") -> respond("")
                body.contains("tools/list") -> respond("""{"jsonrpc":"2.0","id":$id,"result":{"tools":[]}}""")
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { config })

        assertTrue(boundary.listTools("server").isEmpty())
        val reachableRevision = boundary.toolCatalogRevision.value
        config = null

        assertFailsWith<McpProtocolException> { boundary.listTools("server") }
        val removedRevision = boundary.toolCatalogRevision.value
        assertTrue(removedRevision > reachableRevision)

        config = McpHttpServer("https://mcp.test/rpc")
        assertTrue(boundary.listTools("server").isEmpty())
        assertTrue(boundary.toolCatalogRevision.value > removedRevision)
        assertEquals(2, initializations)
        client.close()
    }

    @Test
    fun disconnectClosesLegacySseSessionAndReopensOnNextUse() = runTest {
        var sseOpens = 0
        val client = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                sseOpens++
                respond(
                    "event: endpoint\ndata: https://mcp.test/messages\n\n",
                    headers = headersOf(HttpHeaders.ContentType, "text/event-stream"),
                )
            } else {
                val body = (request.body as TextContent).text
                when {
                    body.contains("initialize") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                    body.contains("notifications/initialized") -> respond("")
                    else -> respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[]}}""")
                }
            }
        })
        val boundary = KtorMcpSessionBoundary(client, {
            McpHttpServer("https://mcp.test/sse", McpHttpTransport.SSE)
        })

        boundary.listTools("sse-server")
        boundary.disconnect("sse-server")
        boundary.listTools("sse-server")

        assertEquals(2, sseOpens)
        client.close()
    }

    @Test
    fun expiredResourceReadSessionReinitializesOnceAndRetriesRead() = runTest {
        var initializations = 0
        var resourceReads = 0
        val readSessionIds = mutableListOf<String?>()
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializations++
                    respond(
                        """{"jsonrpc":"2.0","id":1,"result":{}}""",
                        headers = headersOf("Mcp-Session-Id" to listOf("resource-session-$initializations")),
                    )
                }
                body.contains("notifications/initialized") -> respond("")
                body.contains("resources/read") -> {
                    readSessionIds.add(request.headers["Mcp-Session-Id"])
                    resourceReads++
                    if (resourceReads == 1) respond("expired", HttpStatusCode.NotFound)
                    else {
                        val requestId = Json.parseToJsonElement(body).jsonObject.getValue("id")
                        respond("""{"jsonrpc":"2.0","id":$requestId,"result":{"contents":[{"uri":"file:///notes.md","text":"Recovered"}]}}""")
                    }
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val contents = boundary.readResource("resource-reconnect", "file:///notes.md")

        assertEquals(2, initializations)
        assertEquals(listOf<String?>("resource-session-1", "resource-session-2"), readSessionIds)
        assertEquals("Recovered", contents.single().text)
        client.close()
    }

    @Test
    fun boundedBodyDecoderPreservesUtf8CharactersSplitAcrossReads() {
        val expected = "MCP returned café, 東京, and 🙂"
        val bytes = expected.encodeToByteArray()
        val split = bytes.indexOfFirst { (it.toInt() and 0xff) >= 0xc0 } + 1

        assertTrue(split in 1 until bytes.size)
        assertEquals(
            expected,
            decodeMcpUtf8Chunks(listOf(bytes.copyOfRange(0, split), bytes.copyOfRange(split, bytes.size)), bytes.size),
        )
    }

    @Test
    fun rejectsToolCallResultWithMissingOrMalformedContent() = runTest {
        var toolCalls = 0
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                else -> {
                    toolCalls++
                    if (toolCalls == 1) respond("""{"jsonrpc":"2.0","id":2,"result":{"isError":false}}""")
                    else respond("""{"jsonrpc":"2.0","id":2,"result":{"content":[null],"isError":false}}""")
                }
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        repeat(2) {
            val failure = assertFailsWith<McpProtocolException> {
                boundary.callTool("bad-tool-result", "lookup", Json.parseToJsonElement("{}").jsonObject)
            }
            assertEquals("MCP tool response is invalid", failure.message)
        }
        assertEquals(2, toolCalls)
        client.close()
    }

    @Test
    fun rejectsResourceReadContentsForAnotherUri() = runTest {
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                else -> respond("""{"jsonrpc":"2.0","id":2,"result":{"contents":[{"uri":"file:///other.md","text":"wrong resource"}]}}""")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val error = assertFailsWith<McpProtocolException> {
            boundary.readResource("resource-server", "file:///requested.md")
        }

        assertEquals("MCP resource response URI does not match request", error.message)
        client.close()
    }

    @Test
    fun expiredListSessionRetriesReadOnceAndFailedToolCallReconnectsOnlyOnNextInvocation() = runTest {
        val sessionsSeen = mutableListOf<String?>()
        var toolListRequests = 0
        var toolCallRequests = 0
        var initializations = 0
        var successfulToolExecutions = 0
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializations++
                    respond("""{"jsonrpc":"2.0","id":1,"result":{}}""", headers = headersOf("Mcp-Session-Id" to listOf("session-$initializations")))
                }
                body.contains("notifications/initialized") -> respond("")
                body.contains("tools/list") -> {
                    sessionsSeen += request.headers["Mcp-Session-Id"]
                    toolListRequests++
                    if (toolListRequests == 1) respond("expired", HttpStatusCode.NotFound)
                    else respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"lookup"}]}}""")
                }
                body.contains("tools/call") -> {
                    toolCallRequests++
                    if (toolCallRequests == 1) respond("expired", HttpStatusCode.NotFound)
                    else {
                        successfulToolExecutions++
                        respond("""{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"ok"}]}}""")
                    }
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        assertEquals("lookup", boundary.listTools("expired-server").single().name)
        assertEquals(listOf<String?>("session-1", "session-2"), sessionsSeen)
        assertEquals(2, initializations)
        assertFailsWith<McpProtocolException> {
            boundary.callTool("expired-server", "lookup", Json.parseToJsonElement("{}").jsonObject)
        }
        assertEquals(1, toolCallRequests)
        assertEquals(2, initializations)
        val recovered = boundary.callTool("expired-server", "lookup", Json.parseToJsonElement("{}").jsonObject)
        assertEquals(2, toolCallRequests)
        assertEquals(3, initializations)
        assertEquals(1, successfulToolExecutions)
        assertEquals("ok", recovered.content.single()["text"]?.jsonPrimitive?.content)
        client.close()
    }

    @Test
    fun reinitializesAndUsesUpdatedCredentialsForResourceAndPromptCalls() = runTest {
        var config = McpHttpServer("https://mcp.test/rpc", headers = mapOf(HttpHeaders.Authorization to "Bearer old"))
        val observedAuthorization = mutableListOf<String?>()
        var initializations = 0
        val client = HttpClient(MockEngine { request ->
            observedAuthorization += request.headers[HttpHeaders.Authorization]
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializations++
                    respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                }
                body.contains("notifications/initialized") -> respond("")
                body.contains("resources/list") -> respond("""{"jsonrpc":"2.0","id":2,"result":{"resources":[]}}""")
                body.contains("prompts/list") -> respond("""{"jsonrpc":"2.0","id":2,"result":{"prompts":[]}}""")
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { config })

        assertTrue(boundary.listResources("mutable-server").isEmpty())
        config = config.copy(headers = mapOf(HttpHeaders.Authorization to "Bearer new"))
        assertTrue(boundary.listPrompts("mutable-server").isEmpty())

        assertEquals(2, initializations)
        assertEquals(listOf<String?>("Bearer old", "Bearer old", "Bearer old", "Bearer new", "Bearer new", "Bearer new"), observedAuthorization)
        client.close()
    }

    @Test
    fun removesSseSessionWhenItsServerIsRemovedAndReinitializesAfterRestore() = runTest {
        var configured: McpHttpServer? = McpHttpServer("https://mcp.test/sse", McpHttpTransport.SSE)
        var sseConnections = 0
        val client = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                sseConnections++
                respond("event: endpoint\ndata: /messages\n\n", headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
            } else {
                val body = (request.body as TextContent).text
                when {
                    body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                    body.contains("notifications/initialized") -> respond("")
                    else -> respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[]}}""")
                }
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { configured })

        assertTrue(boundary.listTools("mutable-sse-server").isEmpty())
        configured = null
        assertFailsWith<McpProtocolException> { boundary.listTools("mutable-sse-server") }
        configured = McpHttpServer("https://mcp.test/sse", McpHttpTransport.SSE)
        assertTrue(boundary.listTools("mutable-sse-server").isEmpty())

        assertEquals(2, sseConnections)
        client.close()
    }

    @Test
    fun resolvesLegacySseRelativeEndpointsAndRejectsCrossOriginAuthRedirects() {
        assertEquals(
            "https://mcp.example/api/messages?session=1",
            resolveMcpSseEndpoint("https://mcp.example/api/sse", "messages?session=1"),
        )
        assertEquals(
            "https://mcp.example/messages",
            resolveMcpSseEndpoint("https://mcp.example/api/sse", "/messages"),
        )
        assertEquals(
            "https://mcp.example/messages",
            resolveMcpSseEndpoint("https://MCP.example:443/api/sse", "https://mcp.example/messages"),
        )
        assertFailsWith<McpProtocolException> {
            resolveMcpSseEndpoint("https://mcp.example/api/sse", "https://attacker.example/collect")
        }
        assertFailsWith<McpProtocolException> {
            resolveMcpSseEndpoint("https://mcp.example/api/sse", "javascript:alert(1)")
        }
    }

    @Test
    fun listsPagedResourceTemplatesInServerOrder() = runTest {
        val cursors = mutableListOf<String?>()
        var page = 0
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond(
                    """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""",
                    headers = headersOf("Mcp-Session-Id" to listOf("template-session")),
                )
                body.contains("notifications/initialized") -> respond("")
                body.contains("resources/templates/list") -> {
                    val cursor = Json.parseToJsonElement(body)
                        .jsonObject["params"]
                        ?.jsonObject
                        ?.get("cursor")
                        ?.jsonPrimitive
                        ?.content
                    cursors += cursor
                    page++
                    if (page == 1) respond(
                        """{"jsonrpc":"2.0","id":2,"result":{"resourceTemplates":[{"uriTemplate":"file:///{name}","name":"By name","description":"Named file","mimeType":"text/plain"}],"nextCursor":"opaque/template-cursor"}}""",
                    ) else respond(
                        """{"jsonrpc":"2.0","id":3,"result":{"resourceTemplates":[{"uriTemplate":"db:///{table}/{id}","name":"Record"}]}}""",
                    )
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val templates = boundary.listResourceTemplates("template-server")

        assertEquals(listOf(null, "opaque/template-cursor"), cursors)
        assertEquals(listOf("file:///{name}", "db:///{table}/{id}"), templates.map(McpRemoteResourceTemplate::uriTemplate))
        assertEquals("By name", templates.first().name)
        assertEquals("Named file", templates.first().description)
        assertEquals("text/plain", templates.first().mimeType)
        client.close()
    }

    @Test
    fun rejectsRepeatedResourceTemplateCursor() = runTest {
        var templateListRequests = 0
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond(
                    """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""",
                    headers = headersOf("Mcp-Session-Id" to listOf("template-loop-session")),
                )
                body.contains("notifications/initialized") -> respond("")
                body.contains("resources/templates/list") -> {
                    templateListRequests++
                    respond(
                        """{"jsonrpc":"2.0","id":${templateListRequests + 1},"result":{"resourceTemplates":[],"nextCursor":"same"}}""",
                    )
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        assertFailsWith<McpProtocolException> { boundary.listResourceTemplates("template-loop-server") }
        assertEquals(2, templateListRequests)
        client.close()
    }

    @Test
    fun listsPagedResourcesAndReturnsBoundedBinaryPayloadForUiExport() = runTest {
        val requests = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            requests += body
            when {
                body.contains("\"method\":\"initialize\"") -> respond(
                    """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""",
                    headers = headersOf("Mcp-Session-Id" to listOf("resource-session")),
                )
                body.contains("notifications/initialized") -> respond("")
                body.contains("resources/list") && body.contains("\"cursor\":\"resource-page-2\"") -> respond(
                    """{"jsonrpc":"2.0","id":3,"result":{"resources":[{"uri":"file:///notes.md","name":"Notes","mimeType":"text/markdown"}]}}""",
                )
                body.contains("resources/list") -> respond(
                    """{"jsonrpc":"2.0","id":2,"result":{"resources":[{"uri":"file:///guide.md","name":"Guide","description":"Read me","mimeType":"text/markdown"}],"nextCursor":"resource-page-2"}}""",
                )
                body.contains("resources/read") -> respond(
                    """{"jsonrpc":"2.0","id":4,"result":{"contents":[{"uri":"file:///guide.md","mimeType":"text/markdown","text":"# Guide"},{"uri":"file:///image.png","mimeType":"image/png","blob":"AAECAw=="}]}}""",
                )
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val resources = boundary.listResources("resource-server")
        val contents = boundary.readResource("resource-server", "file:///guide.md")

        assertEquals(listOf("file:///guide.md", "file:///notes.md"), resources.map(McpRemoteResource::uri))
        assertEquals("Read me", resources.first().description)
        assertEquals("# Guide", contents.first().text)
        assertTrue(contents.last().hasBlob)
        assertEquals("AAECAw==", contents.last().blobBase64)
        assertEquals(false, contents.last().blobTooLarge)
        assertEquals(null, contents.last().text)
        assertTrue(requests.last().contains("file:///guide.md"))
        client.close()
    }

    @Test
    fun oversizedResourceBlobIsMarkedButNotRetained() = runTest {
        val largeBlob = "A".repeat(MAX_MCP_RESOURCE_BLOB_BASE64_CHARACTERS + 4)
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            val id = Json.parseToJsonElement(body).jsonObject["id"]
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                body.contains("resources/read") -> respond(
                    """{"jsonrpc":"2.0","id":$id,"result":{"contents":[{"uri":"file:///large.png","mimeType":"image/png","blob":"$largeBlob"}]}}""",
                )
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val content = boundary.readResource("large-resource", "file:///large.png").single()

        assertTrue(content.hasBlob)
        assertEquals(null, content.blobBase64)
        assertTrue(content.blobTooLarge)
        client.close()
    }

    @Test
    fun listsEveryToolsPageWithOpaqueCursorAndSessionAuthentication() = runTest {
        val cursors = mutableListOf<String?>()
        var listRequests = 0
        var allRequestsUseSession = true
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer secret", request.headers[HttpHeaders.Authorization])
            if (request.url.encodedPath == "/rpc" && request.body is TextContent) {
                val body = (request.body as TextContent).text
                if (body.contains("notifications/initialized")) {
                    allRequestsUseSession = allRequestsUseSession && request.headers["Mcp-Session-Id"] == "session-7"
                    respond("")
                } else when {
                    body.contains("\"method\":\"initialize\"") -> respond(
                        """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""",
                        headers = headersOf("Mcp-Session-Id" to listOf("session-7")),
                    )
                    body.contains("tools/list") -> {
                        allRequestsUseSession = allRequestsUseSession && request.headers["Mcp-Session-Id"] == "session-7"
                        cursors += Json.parseToJsonElement(body)
                            .jsonObject["params"]
                            ?.jsonObject
                            ?.get("cursor")
                            ?.jsonPrimitive
                            ?.content
                        listRequests++
                        if (listRequests == 1) {
                            respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"first"}],"nextCursor":"opaque/next?token"}}""")
                        } else {
                            respond("""{"jsonrpc":"2.0","id":3,"result":{"tools":[{"name":"second"}]}}""")
                        }
                    }
                    else -> error("Unexpected MCP request")
                }
            } else error("Unexpected MCP request shape")
        })
        val boundary = KtorMcpSessionBoundary(client, {
            McpHttpServer("https://mcp.test/rpc", headers = mapOf("Authorization" to "Bearer secret"))
        })

        val tools = boundary.listTools("paged-server")

        assertEquals(listOf("first", "second"), tools.map(McpRemoteTool::name))
        assertEquals(listOf<String?>(null, "opaque/next?token"), cursors)
        assertEquals(2, listRequests)
        assertTrue(allRequestsUseSession)
        client.close()
    }

    @Test
    fun rejectsRepeatedToolsListCursorWithoutLooping() = runTest {
        var listRequests = 0
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                else -> {
                    listRequests++
                    val requestId = Json.parseToJsonElement(body).jsonObject.getValue("id").jsonPrimitive.content
                    respond("""{"jsonrpc":"2.0","id":$requestId,"result":{"tools":[],"nextCursor":"repeat-cursor"}}""")
                }
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val failure = assertFailsWith<McpProtocolException> { boundary.listTools("looping-server") }

        assertEquals("MCP tools/list cursor repeated", failure.message)
        assertEquals(2, listRequests)
        client.close()
    }

    @Test
    fun listsAndGetsPromptsWithSessionAuthAndPreservesMixedContent() = runTest {
        var promptPages = 0
        var sessionHeadersValid = true
        var getArgumentsJson = ""
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer prompt-secret", request.headers[HttpHeaders.Authorization])
            val body = (request.body as TextContent).text
            if (body.contains("notifications/initialized")) {
                sessionHeadersValid = sessionHeadersValid && request.headers["Mcp-Session-Id"] == "prompt-session"
                respond("")
            } else when {
                body.contains("\"method\":\"initialize\"") -> respond(
                    """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""",
                    headers = headersOf("Mcp-Session-Id" to listOf("prompt-session")),
                )
                body.contains("prompts/list") -> {
                    sessionHeadersValid = sessionHeadersValid && request.headers["Mcp-Session-Id"] == "prompt-session"
                    promptPages++
                    if (promptPages == 1) respond(
                        """{"jsonrpc":"2.0","id":2,"result":{"prompts":[{"name":"summarize","description":"Summarize document","arguments":[{"name":"format","required":true}]}],"nextCursor":"prompt-page-2"}}""",
                    ) else respond("""{"jsonrpc":"2.0","id":3,"result":{"prompts":[{"name":"translate"}]}}""")
                }
                body.contains("prompts/get") -> {
                    sessionHeadersValid = sessionHeadersValid && request.headers["Mcp-Session-Id"] == "prompt-session"
                    getArgumentsJson = body
                    respond("""{"jsonrpc":"2.0","id":4,"result":{"description":"Ready","messages":[{"role":"user","content":{"type":"text","text":"Summarize this"}},{"role":"assistant","content":{"type":"image","data":"AA==","mimeType":"image/png"}}]}}""")
                }
                else -> error("Unexpected MCP request")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, {
            McpHttpServer("https://mcp.test/rpc", headers = mapOf("Authorization" to "Bearer prompt-secret"))
        })

        val prompts = boundary.listPrompts("prompt-server")
        val rendered = boundary.getPrompt("prompt-server", "summarize", Json.parseToJsonElement("""{"format":"bullets"}""").jsonObject)

        assertEquals(listOf("summarize", "translate"), prompts.map(McpRemotePrompt::name))
        assertEquals(true, prompts.first().arguments.single().required)
        assertEquals("Ready", rendered.description)
        assertEquals(2, rendered.messages.size)
        assertTrue(rendered.messages.last().toString().contains("image/png"))
        assertTrue(getArgumentsJson.contains("\"format\":\"bullets\""))
        assertEquals(2, promptPages)
        assertTrue(sessionHeadersValid)
        client.close()
    }

    @Test
    fun rejectsOversizedPromptResponseWithoutEchoingItsContents() = runTest {
        val sensitive = "oversized-private-prompt-content"
        val oversized = """{"jsonrpc":"2.0","id":2,"result":{"prompts":[{"name":"$sensitive"}],"padding":""" +
            "x".repeat(1_048_600) + """"}"}"""
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                body.contains("notifications/initialized") -> respond("")
                else -> respond(oversized)
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val failure = assertFailsWith<McpProtocolException> { boundary.listPrompts("oversized-server") }

        assertEquals("MCP response exceeded the size limit", failure.message)
        assertTrue(failure.message.orEmpty().let { !it.contains(sensitive) })
        client.close()
    }

    @Test
    fun initializesListsToolsAndCallsRemoteToolOverStreamableHttp() = runTest {
        val requests = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer test", request.headers[HttpHeaders.Authorization])
            val body = (request.body as TextContent).text
            requests += body
            val response = when {
                body.contains("\"method\":\"initialize\"") -> """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}"""
                body.contains("notifications/initialized") -> ""
                body.contains("tools/list") -> """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"search","description":"Search","inputSchema":{"type":"object","properties":{"query":{"type":"string"}}}}]}}"""
                else -> """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"found"}],"structuredContent":{"count":1},"isError":true}}"""
            }
            respond(response, headers = headersOf(
                HttpHeaders.ContentType to listOf("application/json"),
                "Mcp-Session-Id" to listOf("sid-1"),
            ))
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc", headers = mapOf("Authorization" to "Bearer test")) })

        val listed = boundary.listTools("server-a")
        val result = boundary.callTool("server-a", "search", Json.parseToJsonElement("""{"query":"hello"}""").let { it as kotlinx.serialization.json.JsonObject })

        assertEquals("search", listed.single().name)
        assertTrue(listed.single().inputSchemaJson.contains("query"))
        assertEquals("found", result.content.single()["text"]?.jsonPrimitive?.content)
        assertEquals("1", result.structuredContent?.get("count")?.jsonPrimitive?.content)
        assertTrue(result.isError)
        assertEquals(4, requests.size)
        assertTrue(requests[0].contains("initialize"))
        assertTrue(requests[1].contains("notifications/initialized"))
        assertTrue(requests[2].contains("tools/list"))
        assertTrue(requests[3].contains("tools/call"))
        client.close()
    }

    @Test
    fun rejectsJsonRpcResponsesWithMismatchedIdsOrInvalidEnvelopes() = runTest {
        var initialize = true
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("notifications/initialized") -> respond("")
                initialize -> {
                    initialize = false
                    respond("""{"jsonrpc":"2.0","id":99,"result":{"protocolVersion":"2025-03-26"}}""")
                }
                else -> respond("""{"jsonrpc":"2.0","id":2,"result":{},"error":{}}""")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val mismatched = assertFailsWith<McpProtocolException> { boundary.listTools("wrong-id-server") }

        assertEquals("MCP response ID does not match request", mismatched.message)
        client.close()
    }

    @Test
    fun rejectsJsonRpcEnvelopeContainingBothResultAndError() = runTest {
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("notifications/initialized") -> respond("")
                body.contains("\"method\":\"initialize\"") -> respond(
                    """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""",
                )
                else -> respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[]},"error":{}}""")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        val invalid = assertFailsWith<McpProtocolException> { boundary.listTools("invalid-envelope-server") }

        assertEquals("MCP server returned an invalid JSON-RPC response", invalid.message)
        client.close()
    }

    @Test
    fun supportsLegacySseEndpointHandshakeAndPropagatesCancellation() = runTest {
        val methods = mutableListOf<HttpMethod>()
        val client = HttpClient(MockEngine { request ->
            methods += request.method
            if (request.method == HttpMethod.Get) {
                respond("event: endpoint\ndata: https://mcp.test/messages\n\n", headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
            } else {
                val body = (request.body as TextContent).text
                val payload = if (body.contains("initialize")) """{"jsonrpc":"2.0","id":1,"result":{}}"""
                else if (body.contains("notifications/initialized")) ""
                else """{"jsonrpc":"2.0","id":2,"result":{"tools":[]}}"""
                respond(payload)
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/sse", McpHttpTransport.SSE) })
        assertTrue(boundary.listTools("server-sse").isEmpty())
        assertEquals(HttpMethod.Get, methods.first())
        assertEquals(3, methods.count { it == HttpMethod.Post })
        client.close()

        val cancelClient = HttpClient(MockEngine { throw CancellationException("cancel") })
        val cancelled = KtorMcpSessionBoundary(cancelClient, { McpHttpServer("https://mcp.test/rpc") })
        assertFailsWith<CancellationException> { cancelled.listTools("server-cancel") }
        cancelClient.close()
    }

    @Test
    fun failedHttpSessionIsDiscardedAndMalformedToolNamesAreIgnored() = runTest {
        var initializeCount = 0
        val challenge = "Bearer resource_metadata=\"https://auth.example.test/.well-known/oauth-protected-resource\""
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializeCount++
                    if (initializeCount == 1) respond(
                        "unauthorized",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf("WWW-Authenticate", challenge),
                    )
                    else respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                }
                body.contains("notifications/initialized") -> respond("")
                else -> respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"  "},{"name":"ok"}]}}""")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        assertFailsWith<McpProtocolException> { boundary.listTools("server-retry") }
        assertEquals(
            "https://auth.example.test/.well-known/oauth-protected-resource",
            McpAuthorizationChallengeRegistry.challenges.value["server-retry"]?.resourceMetadataUrl,
        )
        val retried = boundary.listTools("server-retry")

        assertEquals(2, initializeCount)
        assertEquals(listOf("ok"), retried.map(McpRemoteTool::name))
        McpAuthorizationChallengeRegistry.clear("server-retry")
        client.close()
    }

    @Test
    fun authorizationChallengeSurvivesTransientHttpFailureAndClearsAfterSuccess() = runTest {
        var initializeCount = 0
        val challenge = "Bearer resource_metadata=\"https://auth.example.test/.well-known/oauth-protected-resource\""
        val client = HttpClient(MockEngine { request ->
            val body = (request.body as TextContent).text
            when {
                body.contains("\"method\":\"initialize\"") -> {
                    initializeCount++
                    when (initializeCount) {
                        1 -> respond("unauthorized", status = HttpStatusCode.Unauthorized, headers = headersOf("WWW-Authenticate", challenge))
                        2 -> respond("temporary failure", status = HttpStatusCode.ServiceUnavailable)
                        else -> respond("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                    }
                }
                body.contains("notifications/initialized") -> respond("")
                else -> respond("""{"jsonrpc":"2.0","id":2,"result":{"tools":[]}}""")
            }
        })
        val boundary = KtorMcpSessionBoundary(client, { McpHttpServer("https://mcp.test/rpc") })

        assertFailsWith<McpProtocolException> { boundary.listTools("server-auth-retry") }
        assertFailsWith<McpProtocolException> { boundary.listTools("server-auth-retry") }
        assertEquals(
            "https://auth.example.test/.well-known/oauth-protected-resource",
            McpAuthorizationChallengeRegistry.challenges.value["server-auth-retry"]?.resourceMetadataUrl,
        )

        assertTrue(boundary.listTools("server-auth-retry").isEmpty())
        assertEquals(null, McpAuthorizationChallengeRegistry.challenges.value["server-auth-retry"])
        McpAuthorizationChallengeRegistry.clear("server-auth-retry")
        client.close()
    }
}
