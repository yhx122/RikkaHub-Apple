package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.tools.McpHttpTransport

/** Safe option passed to assistant configuration; it contains no endpoint headers or credentials. */
data class AssistantMcpServerOption(val id: String, val name: String, val enabled: Boolean)

data class AndroidMcpServerCatalog(val servers: List<AndroidMcpServerConfigRecord> = emptyList()) {
    fun assistantOptions(): List<AssistantMcpServerOption> = servers.map {
        AssistantMcpServerOption(it.id, it.name, it.enabled)
    }
}

/** Host preference boundary. Serialized values contain no header values or OAuth token state. */
interface AndroidMcpServerCatalogStore {
    fun read(): String?
    fun write(serializedCatalog: String): Boolean
}

class AndroidMcpServerCatalogRepository(
    private val store: AndroidMcpServerCatalogStore,
    private val json: Json = Json,
) {
    fun list(): List<AndroidMcpServerConfigRecord> = load().servers

    fun load(): AndroidMcpServerCatalog {
        val source = store.read() ?: return AndroidMcpServerCatalog()
        val decoded = AndroidMcpServerConfigJsonDecoder.decode(source)
        if (decoded.issues.isNotEmpty()) {
            require(store.write(serialize(AndroidMcpServerCatalog()))) {
                "Invalid MCP server records could not be removed from local preferences."
            }
            error("MCP server catalog contains invalid records.")
        }
        val servers = decoded.records
        val catalog = AndroidMcpServerCatalog(servers)
        val sanitized = serialize(catalog)
        if (source != sanitized) require(store.write(sanitized)) { "MCP server credentials could not be removed from local preferences." }
        require(servers.map(AndroidMcpServerConfigRecord::id).distinct().size == servers.size) {
            "MCP server IDs must be unique."
        }
        return catalog
    }

    fun update(server: AndroidMcpServerConfigRecord): Boolean {
        if (!isValid(server)) return false
        val current = load()
        val index = current.servers.indexOfFirst { it.id == server.id }
        val nextServers = if (index < 0) current.servers + server else current.servers.toMutableList().also { it[index] = server }
        return save(AndroidMcpServerCatalog(nextServers))
    }

    fun remove(id: String): Boolean {
        val current = load()
        if (current.servers.none { it.id == id }) return false
        return save(AndroidMcpServerCatalog(current.servers.filterNot { it.id == id }))
    }

    /** Replaces the full sanitized catalog after a reviewed backup import. */
    fun replace(catalog: AndroidMcpServerCatalog): Boolean = save(catalog)

    private fun save(catalog: AndroidMcpServerCatalog): Boolean {
        if (catalog.servers.map(AndroidMcpServerConfigRecord::id).distinct().size != catalog.servers.size ||
            catalog.servers.any { !isValid(it) }
        ) return false
        return store.write(serialize(catalog))
    }

    private fun serialize(catalog: AndroidMcpServerCatalog): String =
        json.encodeToString(JsonArray.serializer(), JsonArray(catalog.servers.map(::encodeServer)))

    private fun encodeServer(server: AndroidMcpServerConfigRecord): JsonObject {
        val commonOptions = JsonObject(server.unknownCommonOptions + buildJsonObject {
            put("enable", server.enabled)
            put("name", server.name)
            put("headers", JsonArray(emptyList()))
            put("tools", JsonArray(server.tools))
        })
        return JsonObject(server.unknownFields + buildJsonObject {
            put("type", if (server.transport == McpHttpTransport.SSE) "sse" else "streamable_http")
            put("id", server.id)
            put("url", server.url)
            put(AndroidMcpServerConfigJsonDecoder.REDACTED_HEADER_NAMES, JsonArray(server.headerNames.map(::JsonPrimitive)))
            put(AndroidMcpServerConfigJsonDecoder.AUTHORIZATION_REQUIRED, server.requiresAuthorization)
            put("commonOptions", commonOptions)
        })
    }

    private fun isValid(server: AndroidMcpServerConfigRecord): Boolean {
        if (server.id.isBlank()) return false
        if (!server.url.startsWith("https://", ignoreCase = true) && !server.url.startsWith("http://", ignoreCase = true)) return false
        val authority = server.url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank() || '@' in authority) return false
        val query = server.url.substringAfter('?', "").substringBefore('#')
        return query.split('&').none { parameter ->
            parameter.substringBefore('=').lowercase().let { key ->
                listOf("authorization", "credential", "password", "secret", "token", "apikey", "accesskey").any(key::contains)
            }
        }
    }
}
