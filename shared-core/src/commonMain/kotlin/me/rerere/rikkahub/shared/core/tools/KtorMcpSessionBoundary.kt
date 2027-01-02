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
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

private const val MAX_MCP_MESSAGE_BYTES = 1_048_576
private const val MAX_MCP_PROMPT_MESSAGES = 100
private const val MAX_MCP_RESOURCE_PAGES = 100
private const val MAX_MCP_RESOURCE_CONTENTS = 100
const val MAX_MCP_RESOURCE_BLOB_BASE64_CHARACTERS = 512 * 1024

enum class McpHttpTransport { STREAMABLE_HTTP, SSE }

/** Emits only when a server changes between reachable and unreachable, for safe registry rebinding. */
interface McpToolCatalogRevisionSource {
    val toolCatalogRevision: StateFlow<Long>
}

private const val MAX_MCP_TOOL_LIST_PAGES = 100

internal fun resolveMcpSseEndpoint(serverUrl: String, advertisedEndpoint: String): String {
    val endpoint = advertisedEndpoint.trim()
    if (endpoint.isEmpty()) throw McpProtocolException("MCP SSE endpoint was not advertised")
    val baseOrigin = mcpHttpOrigin(serverUrl) ?: throw McpProtocolException("MCP SSE server URL is invalid")
    val resolved = when {
        mcpHttpOrigin(endpoint) != null -> endpoint
        hasMcpUriScheme(endpoint) -> throw McpProtocolException("MCP SSE endpoint URL is unsupported")
        endpoint.startsWith("//") -> "${baseOrigin.scheme}:$endpoint"
        endpoint.startsWith("/") -> baseOrigin.value + endpoint
        endpoint.startsWith("?") -> {
            val basePath = serverUrl.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
            baseOrigin.value + if (basePath.isEmpty()) "/$endpoint" else "/$basePath$endpoint"
        }
        else -> {
            val basePath = serverUrl.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
            val parentPath = basePath.substringBeforeLast('/', "")
            baseOrigin.value + "/" + (if (parentPath.isEmpty()) "" else "$parentPath/") + endpoint
        }
    }
    val endpointOrigin = mcpHttpOrigin(resolved) ?: throw McpProtocolException("MCP SSE endpoint URL is invalid")
    if (endpointOrigin != baseOrigin) throw McpProtocolException("MCP SSE endpoint must use the configured server origin")
    return resolved
}

private fun hasMcpUriScheme(value: String): Boolean {
    val colon = value.indexOf(':')
    if (colon <= 0) return false
    val firstSlash = value.indexOf('/')
    if (firstSlash >= 0 && firstSlash < colon) return false
    val scheme = value.substring(0, colon)
    return scheme.first().isLetter() && scheme.drop(1).all {
        it.isLetterOrDigit() || it == '+' || it == '-' || it == '.'
    }
}

private data class McpHttpOrigin(val scheme: String, val authority: String) {
    val value: String get() = "$scheme://$authority"
}

private fun mcpHttpOrigin(url: String): McpHttpOrigin? {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return null
    val scheme = url.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return null
    val authority = url.substring(schemeEnd + 3).takeWhile { it != '/' && it != '?' && it != '#' }
    if (authority.isBlank() || '@' in authority || authority.any(Char::isWhitespace)) return null
    val normalizedAuthority = authority.lowercase().let {
        when {
            scheme == "https" && it.endsWith(":443") -> it.removeSuffix(":443")
            scheme == "http" && it.endsWith(":80") -> it.removeSuffix(":80")
            else -> it
        }
    }
    return McpHttpOrigin(scheme, normalizedAuthority)
}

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
) : McpSessionBoundary, McpPromptBoundary, McpResourceBoundary, McpToolCatalogRevisionSource {
    private data class Session(
        val serverId: String,
        val server: McpHttpServer,
        var sessionId: String? = null,
        var nextId: Int = 1,
        var endpoint: String = server.url,
        var sseResponse: HttpResponse? = null,
    )
    private val sessions = mutableMapOf<String, Session>()
    private val serverLocks = mutableMapOf<String, Mutex>()
    private val serverLocksGuard = Mutex()
    private val reachableServers = mutableSetOf<String>()
    private val mutableToolCatalogRevision = MutableStateFlow(0L)
    override val toolCatalogRevision: StateFlow<Long> = mutableToolCatalogRevision.asStateFlow()

    private suspend fun markReachable(serverId: String) = serverLocksGuard.withLock {
        if (reachableServers.add(serverId)) mutableToolCatalogRevision.value++
    }

    private suspend fun markUnreachable(serverId: String) = serverLocksGuard.withLock {
        if (reachableServers.remove(serverId)) mutableToolCatalogRevision.value++
    }

    private suspend fun lockForServer(serverId: String): Mutex = serverLocksGuard.withLock {
        serverLocks.getOrPut(serverId, ::Mutex)
    }

    /** Closes any cached HTTP/SSE session for a server without disturbing other servers. */
    suspend fun disconnect(serverId: String) {
        if (serverId.isBlank()) return
        lockForServer(serverId).withLock {
            discardSession(serverId)
            markUnreachable(serverId)
        }
    }

    override suspend fun listTools(serverId: String): List<McpRemoteTool> = lockForServer(serverId).withLock {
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
                }, retryExpiredSession = true)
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
            markReachable(serverId)
            tools.values.toList()
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    override suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpRemoteToolResult = lockForServer(serverId).withLock {
        require(toolName.isNotBlank()) { "MCP tool name is required" }
        val active = session(serverId)
        try {
            val result = rpc(active, "tools/call", buildJsonObject {
                put("name", toolName)
                put("arguments", arguments)
            })
            val content = result["content"] as? JsonArray
                ?: throw McpProtocolException("MCP tool response is invalid")
            if (content.any { it !is JsonObject }) throw McpProtocolException("MCP tool response is invalid")
            val structuredContent = result["structuredContent"]?.let { value ->
                value as? JsonObject ?: throw McpProtocolException("MCP tool response is invalid")
            }
            markReachable(serverId)
            McpRemoteToolResult(content.map { it.jsonObject }, result["isError"] == JsonPrimitive(true), structuredContent)
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    override suspend fun listPrompts(serverId: String): List<McpRemotePrompt> = lockForServer(serverId).withLock {
        try {
            val active = session(serverId)
            val prompts = linkedMapOf<String, McpRemotePrompt>()
            val seenCursors = mutableSetOf<String>()
            var cursor: String? = null
            var pages = 0
            do {
                if (pages++ >= MAX_MCP_TOOL_LIST_PAGES) throw McpProtocolException("MCP prompts/list exceeded the page limit")
                val result = rpc(active, "prompts/list", buildJsonObject {
                    cursor?.let { put("cursor", it) }
                }, retryExpiredSession = true)
                val entries = result["prompts"] as? JsonArray
                    ?: throw McpProtocolException("MCP prompts/list response is invalid")
                entries.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val arguments = (item["arguments"] as? JsonArray).orEmpty().mapNotNull { argument ->
                        val value = argument as? JsonObject ?: return@mapNotNull null
                        val argumentName = value["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                            ?: return@mapNotNull null
                        McpPromptArgument(
                            name = argumentName,
                            description = value["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            required = value["required"] == JsonPrimitive(true),
                        )
                    }
                    McpRemotePrompt(name, item["description"]?.jsonPrimitive?.contentOrNull.orEmpty(), arguments)
                }.forEach { prompt -> prompts[prompt.name] = prompt }
                val nextCursor = (result["nextCursor"] as? JsonPrimitive)
                    ?.takeIf(JsonPrimitive::isString)
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
                if (nextCursor != null && !seenCursors.add(nextCursor)) {
                    throw McpProtocolException("MCP prompts/list cursor repeated")
                }
                cursor = nextCursor
            } while (cursor != null)
            markReachable(serverId)
            prompts.values.toList()
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    override suspend fun getPrompt(
        serverId: String,
        promptName: String,
        arguments: JsonObject,
    ): McpRemotePromptResult = lockForServer(serverId).withLock {
        require(promptName.isNotBlank()) { "MCP prompt name is required" }
        try {
            val active = session(serverId)
            val result = rpc(active, "prompts/get", buildJsonObject {
                put("name", promptName)
                put("arguments", arguments)
            }, retryExpiredSession = true)
            val rawMessages = result["messages"] as? JsonArray
                ?: throw McpProtocolException("MCP prompts/get response is invalid")
            if (rawMessages.size > MAX_MCP_PROMPT_MESSAGES) throw McpProtocolException("MCP prompt response exceeded the message limit")
            val messages = rawMessages.map { it as? JsonObject ?: throw McpProtocolException("MCP prompt response is invalid") }
            markReachable(serverId)
            McpRemotePromptResult(result["description"]?.jsonPrimitive?.contentOrNull, messages)
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    override suspend fun listResources(serverId: String): List<McpRemoteResource> = lockForServer(serverId).withLock {
        try {
            val active = session(serverId)
            val resources = linkedMapOf<String, McpRemoteResource>()
            val seenCursors = mutableSetOf<String>()
            var cursor: String? = null
            var pages = 0
            do {
                if (pages++ >= MAX_MCP_RESOURCE_PAGES) throw McpProtocolException("MCP resources/list exceeded the page limit")
                val result = rpc(active, "resources/list", buildJsonObject {
                    cursor?.let { put("cursor", it) }
                }, retryExpiredSession = true)
                val entries = result["resources"] as? JsonArray
                    ?: throw McpProtocolException("MCP resources/list response is invalid")
                entries.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val uri = item["uri"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                        ?: return@mapNotNull null
                    val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                        ?: uri
                    McpRemoteResource(
                        uri = uri,
                        name = name,
                        description = item["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        mimeType = item["mimeType"]?.jsonPrimitive?.contentOrNull,
                    )
                }.forEach { resource -> resources[resource.uri] = resource }
                val nextCursor = (result["nextCursor"] as? JsonPrimitive)
                    ?.takeIf(JsonPrimitive::isString)
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
                if (nextCursor != null && !seenCursors.add(nextCursor)) {
                    throw McpProtocolException("MCP resources/list cursor repeated")
                }
                cursor = nextCursor
            } while (cursor != null)
            markReachable(serverId)
            resources.values.toList()
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    override suspend fun readResource(serverId: String, uri: String): List<McpRemoteResourceContent> = lockForServer(serverId).withLock {
        require(uri.isNotBlank()) { "MCP resource URI is required" }
        try {
            val active = session(serverId)
            val result = rpc(active, "resources/read", buildJsonObject { put("uri", uri) }, retryExpiredSession = true)
            val contents = result["contents"] as? JsonArray
                ?: throw McpProtocolException("MCP resources/read response is invalid")
            if (contents.size > MAX_MCP_RESOURCE_CONTENTS) throw McpProtocolException("MCP resource response exceeded the content limit")
            val decodedContents = contents.map { element ->
                val item = element as? JsonObject ?: throw McpProtocolException("MCP resource response is invalid")
                val resourceUri = item["uri"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                    ?: throw McpProtocolException("MCP resource response is invalid")
                val text = item["text"]?.jsonPrimitive?.takeIf(JsonPrimitive::isString)?.contentOrNull
                val blob = item["blob"]?.jsonPrimitive?.takeIf(JsonPrimitive::isString)?.contentOrNull
                val hasBlob = !blob.isNullOrEmpty()
                val blobTooLarge = blob != null && blob.isNotEmpty() && blob.length > MAX_MCP_RESOURCE_BLOB_BASE64_CHARACTERS
                McpRemoteResourceContent(
                    uri = resourceUri,
                    mimeType = item["mimeType"]?.jsonPrimitive?.contentOrNull,
                    text = text,
                    hasBlob = hasBlob,
                    blobBase64 = blob?.takeIf { hasBlob && !blobTooLarge },
                    blobTooLarge = blobTooLarge,
                )
            }
            if (decodedContents.none { it.uri == uri }) {
                throw McpProtocolException("MCP resource response URI does not match request")
            }
            markReachable(serverId)
            decodedContents
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    override suspend fun listResourceTemplates(serverId: String): List<McpRemoteResourceTemplate> = lockForServer(serverId).withLock {
        try {
            val active = session(serverId)
            val templates = linkedMapOf<String, McpRemoteResourceTemplate>()
            val seenCursors = mutableSetOf<String>()
            var cursor: String? = null
            var pages = 0
            do {
                if (pages++ >= MAX_MCP_RESOURCE_PAGES) {
                    throw McpProtocolException("MCP resources/templates/list exceeded the page limit")
                }
                val result = rpc(active, "resources/templates/list", buildJsonObject {
                    cursor?.let { put("cursor", it) }
                }, retryExpiredSession = true)
                val entries = result["resourceTemplates"] as? JsonArray
                    ?: throw McpProtocolException("MCP resources/templates/list response is invalid")
                entries.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val uriTemplate = item["uriTemplate"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                        ?: uriTemplate
                    McpRemoteResourceTemplate(
                        uriTemplate = uriTemplate,
                        name = name,
                        description = item["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        mimeType = item["mimeType"]?.jsonPrimitive?.contentOrNull,
                    )
                }.forEach { template -> templates[template.uriTemplate] = template }
                val nextCursor = (result["nextCursor"] as? JsonPrimitive)
                    ?.takeIf(JsonPrimitive::isString)
                    ?.contentOrNull
                    ?.takeIf(String::isNotBlank)
                if (nextCursor != null && !seenCursors.add(nextCursor)) {
                    throw McpProtocolException("MCP resources/templates/list cursor repeated")
                }
                cursor = nextCursor
            } while (cursor != null)
            markReachable(serverId)
            templates.values.toList()
        } catch (failure: Exception) {
            discardSession(serverId)
            markUnreachable(serverId)
            throw failure
        }
    }

    private suspend fun session(serverId: String): Session {
        require(serverId.isNotBlank()) { "MCP server ID is required" }
        val config = resolveServer(serverId) ?: run {
            discardSession(serverId)
            // The server may have been removed from settings while its session was
            // previously reachable. Publish the transition even though no new session
            // can be created, so chat registries drop its stale tool definitions.
            markUnreachable(serverId)
            throw McpProtocolException("MCP server is not configured")
        }
        val existing = sessions[serverId]
        if (existing != null && existing.server == config) return existing
        if (existing != null) markUnreachable(serverId)
        discardSession(serverId)
        val created = Session(serverId, config)
        try {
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
        } catch (failure: Exception) {
            closeSse(created)
            throw failure
        }
    }

    /** Legacy SSE holds a response body open; discard it whenever its session becomes unusable. */
    private suspend fun discardSession(serverId: String) {
        sessions.remove(serverId)?.let { closeSse(it) }
    }

    private suspend fun closeSse(session: Session) {
        session.sseResponse?.bodyAsChannel()?.cancel(CancellationException("MCP SSE session closed"))
        session.sseResponse = null
    }

    private suspend fun rpc(
        session: Session,
        method: String,
        params: JsonObject,
        retryExpiredSession: Boolean = false,
    ): JsonObject {
        val id = session.nextId++
        val response = try {
            send(session, buildJsonObject {
                put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
            })
        } catch (failure: McpProtocolException) {
            if (!retryExpiredSession || failure.statusCode != 404) throw failure
            discardSession(session.serverId)
            return rpc(this.session(session.serverId), method, params, retryExpiredSession = false)
        }
        if (response["error"] != null) throw McpProtocolException("MCP request failed")
        return response["result"] as? JsonObject ?: throw McpProtocolException("MCP response is invalid")
    }

    private suspend fun sendNotification(session: Session, method: String) {
        val response = post(session, buildJsonObject { put("jsonrpc", "2.0"); put("method", method) })
        if (response.status.value !in 200..299) {
            throw McpProtocolException("MCP initialization notification failed")
        }
    }

    private suspend fun send(session: Session, request: JsonObject): JsonObject {
        val response = post(session, request)
        if (response.status.value !in 200..299) {
            throw McpProtocolException("MCP server returned HTTP ${response.status.value}", response.status.value)
        }
        val body = response.readBoundedMcpBody()
        val payload = if (response.headers[HttpHeaders.ContentType]?.contains("text/event-stream", true) == true) {
            body.lineSequence().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }.firstOrNull { it.isNotEmpty() }
                ?: throw McpProtocolException("MCP server returned an empty event stream")
        } else body
        val envelope = try {
            json.parseToJsonElement(payload).jsonObject
        } catch (_: Exception) {
            throw McpProtocolException("MCP server returned invalid JSON")
        }
        if (envelope["jsonrpc"] != JsonPrimitive("2.0")) {
            throw McpProtocolException("MCP server returned an invalid JSON-RPC version")
        }
        if (envelope["id"] != request["id"]) {
            throw McpProtocolException("MCP response ID does not match request")
        }
        val hasResult = envelope.containsKey("result")
        val hasError = envelope.containsKey("error")
        if (hasResult == hasError || (hasError && envelope["error"] !is JsonObject)) {
            throw McpProtocolException("MCP server returned an invalid JSON-RPC response")
        }
        return envelope
    }

    private suspend fun post(session: Session, request: JsonObject): HttpResponse {
        val body = json.encodeToString(JsonObject.serializer(), request)
        if (body.encodeToByteArray().size > MAX_MCP_MESSAGE_BYTES) throw McpProtocolException("MCP request exceeded the size limit")
        return client.post(session.endpoint) {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            session.sessionId?.let { header("Mcp-Session-Id", it) }
            session.server.headers.forEach { (name, value) -> header(name, value) }
            setBody(body)
        }.also { response ->
            recordAuthorizationChallenge(session, response.status.value, response.headers["WWW-Authenticate"])
            response.headers["Mcp-Session-Id"]?.let { session.sessionId = it }
        }
    }

    private suspend fun io.ktor.client.statement.HttpResponse.readBoundedMcpBody(): String {
        val channel = bodyAsChannel()
        val buffer = ByteArray(8_192)
        val chunks = mutableListOf<ByteArray>()
        var totalBytes = 0
        while (true) {
            val read = channel.readAvailable(buffer, 0, minOf(buffer.size, MAX_MCP_MESSAGE_BYTES - totalBytes + 1))
            if (read < 0) break
            if (read == 0) continue
            totalBytes += read
            if (totalBytes > MAX_MCP_MESSAGE_BYTES) throw McpProtocolException("MCP response exceeded the size limit")
            // HTTP reads may split a multi-byte UTF-8 sequence. Decode only after joining
            // the bounded byte chunks; decoding each chunk separately corrupts those chars.
            chunks += buffer.copyOf(read)
        }
        return decodeMcpUtf8Chunks(chunks, totalBytes)
    }

    /** Legacy SSE keeps its GET stream open and advertises a separate POST message endpoint. */
    private suspend fun openSse(session: Session) {
        val response = client.get(session.server.url) {
            header(HttpHeaders.Accept, "text/event-stream")
            session.server.headers.forEach { (name, value) -> header(name, value) }
        }
        if (response.status.value !in 200..299) {
            recordAuthorizationChallenge(session, response.status.value, response.headers["WWW-Authenticate"])
            response.bodyAsChannel().cancel(CancellationException("MCP SSE connection rejected"))
            throw McpProtocolException("MCP SSE connection failed")
        }
        session.sseResponse = response
        val channel = response.bodyAsChannel()
        var endpointEvent = false
        while (!channel.isClosedForRead) {
            val line = channel.readUTF8Line() ?: break
            if (line == "event: endpoint") endpointEvent = true
            if (endpointEvent && line.startsWith("data:")) {
                val endpoint = line.removePrefix("data:").trim()
                if (endpoint.isNotEmpty()) {
                    session.endpoint = resolveMcpSseEndpoint(session.server.url, endpoint)
                    return
                }
            }
        }
        throw McpProtocolException("MCP SSE endpoint was not advertised")
    }

    private fun recordAuthorizationChallenge(session: Session, statusCode: Int, challenge: String?) {
        when {
            statusCode == 401 -> McpAuthorizationChallengeRegistry.record(session.serverId, challenge)
            statusCode in 200..299 -> McpAuthorizationChallengeRegistry.clear(session.serverId)
        }
    }
}

internal fun decodeMcpUtf8Chunks(chunks: List<ByteArray>, totalBytes: Int): String {
    require(totalBytes >= 0)
    val bytes = ByteArray(totalBytes)
    var offset = 0
    for (chunk in chunks) {
        require(chunk.size <= totalBytes - offset) { "MCP body chunks exceed the declared size" }
        chunk.copyInto(bytes, destinationOffset = offset)
        offset += chunk.size
    }
    require(offset == totalBytes) { "MCP body chunks do not match the declared size" }
    return bytes.decodeToString()
}

class McpProtocolException(message: String, val statusCode: Int? = null) : IllegalStateException(message)
