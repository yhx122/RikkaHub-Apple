package me.rerere.rikkahub.shared.core.tools

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

enum class McpHttpTransport { STREAMABLE_HTTP, SSE }

private const val MAX_MCP_TOOL_LIST_PAGES = 100

data class McpHttpServer(
    val url: String,
    val transport: McpHttpTransport = McpHttpTransport.STREAMABLE_HTTP,
    val headers: Map<String, String> = emptyMap(),
    val clientName: String = "RikkaHub Apple",
    val clientVersion: String = "1.0",
) {
    /** Requests can contain endpoint and authentication data; never print those values by default. */
    override fun toString(): String =
        "McpHttpServer(transport=$transport, configuredHeaders=${headers.size}, endpoint=<redacted>)"
}

/** Stateful MCP 2025-03-26 HTTP boundary. One instance owns sessions keyed by the app's server ID. */
class KtorMcpSessionBoundary(
    private val client: HttpClient,
    private val resolveServer: (String) -> McpHttpServer?,
    private val json: Json = Json,
) : McpSessionBoundary {
    private data class Session(
        val server: McpHttpServer,
        var sessionId: String? = null,
        var nextId: Int = 1,
        var endpoint: String = server.url,
        var sseResponse: HttpResponse? = null,
    )
    private val sessions = mutableMapOf<String, Session>()
    private val mutex = Mutex()

    override suspend fun listTools(serverId: String): List<McpRemoteTool> = mutex.withLock {
        val active = session(serverId)
        try {
            val tools = linkedMapOf<String, McpRemoteTool>()
            val seenCursors = mutableSetOf<String>()
            var cursor: String? = null
            var pages = 0
            do {
                if (pages++ >= MAX_MCP_TOOL_LIST_PAGES) throw McpProtocolException("MCP tools/list exceeded the page limit")
                val result = rpc(active, "tools/list", buildJsonObject {
                    cursor?.let { put("cursor", it) }
                })
                val pageTools = result["tools"] as? JsonArray
                    ?: throw McpProtocolException("MCP tools/list response is invalid")
                pageTools.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val schema = item["inputSchema"] as? JsonObject ?: buildJsonObject { put("type", "object") }
                    McpRemoteTool(name, item["description"]?.jsonPrimitive?.contentOrNull.orEmpty(), json.encodeToString(JsonObject.serializer(), schema))
                }.forEach { tool -> tools[tool.name] = tool }
                val nextCursor = (result["nextCursor"] as? JsonPrimitive)
                    ?.takeIf(JsonPrimitive::isString)
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
                if (nextCursor != null && !seenCursors.add(nextCursor)) {
                    throw McpProtocolException("MCP tools/list cursor repeated")
                }
                cursor = nextCursor
            } while (cursor != null)
            tools.values.toList()
        } catch (failure: Exception) {
            sessions.remove(serverId)
            throw failure
        }
    }

    override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult = mutex.withLock {
        require(toolName.isNotBlank()) { "MCP tool name is required" }
        val active = session(serverId)
        try {
            val result = rpc(active, "tools/call", buildJsonObject {
                put("name", toolName)
                put("arguments", arguments)
            })
            McpRemoteToolResult((result["content"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty(), result["isError"] == JsonPrimitive(true))
        } catch (failure: Exception) {
            sessions.remove(serverId)
            throw failure
        }
    }

    private suspend fun session(serverId: String): Session {
        require(serverId.isNotBlank()) { "MCP server ID is required" }
        val config = resolveServer(serverId) ?: throw McpProtocolException("MCP server is not configured")
        val existing = sessions[serverId]
        if (existing != null && existing.server == config) return existing
        val created = Session(config)
        if (config.transport == McpHttpTransport.SSE) openSse(created)
        val response = send(created, buildJsonObject {
            put("jsonrpc", "2.0"); put("id", created.nextId++); put("method", "initialize")
            put("params", buildJsonObject {
                put("protocolVersion", "2025-03-26")
                put("capabilities", buildJsonObject {})
                put("clientInfo", buildJsonObject { put("name", config.clientName); put("version", config.clientVersion) })
            })
        })
        response["result"] as? JsonObject ?: throw McpProtocolException("MCP initialization failed")
        sendNotification(created, "notifications/initialized")
        sessions[serverId] = created
        return created
    }

    private suspend fun rpc(session: Session, method: String, params: JsonObject): JsonObject {
        val id = session.nextId++
        val response = send(session, buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
        })
        if (response["error"] != null) throw McpProtocolException("MCP request failed")
        return response["result"] as? JsonObject ?: throw McpProtocolException("MCP response is invalid")
    }

    private suspend fun sendNotification(session: Session, method: String) {
        val response = post(session, buildJsonObject { put("jsonrpc", "2.0"); put("method", method) })
        if (response.status.value !in 200..299) throw McpProtocolException("MCP initialization notification failed")
    }

    private suspend fun send(session: Session, request: JsonObject): JsonObject {
        val response = post(session, request)
        if (response.status.value !in 200..299) throw McpProtocolException("MCP server returned HTTP ${response.status.value}")
        val body = response.bodyAsText()
        val payload = if (response.headers[HttpHeaders.ContentType]?.contains("text/event-stream", true) == true) {
            body.lineSequence().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }.firstOrNull { it.isNotEmpty() }
                ?: throw McpProtocolException("MCP server returned an empty event stream")
        } else body
        return try { json.parseToJsonElement(payload).jsonObject } catch (_: Exception) { throw McpProtocolException("MCP server returned invalid JSON") }
    }

    private suspend fun post(session: Session, request: JsonObject): HttpResponse = client.post(session.endpoint) {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Accept, "application/json, text/event-stream")
        session.sessionId?.let { header("Mcp-Session-Id", it) }
        session.server.headers.forEach { (name, value) -> header(name, value) }
        setBody(json.encodeToString(JsonObject.serializer(), request))
    }.also { response ->
        response.headers["Mcp-Session-Id"]?.let { session.sessionId = it }
    }

    /** Legacy SSE keeps its GET stream open and advertises a separate POST message endpoint. */
    private suspend fun openSse(session: Session) {
        val response = client.get(session.server.url) {
            header(HttpHeaders.Accept, "text/event-stream")
            session.server.headers.forEach { (name, value) -> header(name, value) }
        }
        if (response.status.value !in 200..299) throw McpProtocolException("MCP SSE connection failed")
        session.sseResponse = response
        val channel = response.bodyAsChannel()
        var endpointEvent = false
        while (!channel.isClosedForRead) {
            val line = channel.readUTF8Line() ?: break
            if (line == "event: endpoint") endpointEvent = true
            if (endpointEvent && line.startsWith("data:")) {
                val endpoint = line.removePrefix("data:").trim()
                if (endpoint.isNotEmpty()) {
                    session.endpoint = endpoint
                    return
                }
            }
        }
        throw McpProtocolException("MCP SSE endpoint was not advertised")
    }
}

class McpProtocolException(message: String) : IllegalStateException(message)
