package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.tools.McpHttpTransport

/** An Android MCP server import with credential values deliberately removed. */
data class AndroidMcpServerConfigRecord(
    val id: String,
    val name: String,
    val url: String,
    val transport: McpHttpTransport,
    val enabled: Boolean,
    val headerNames: List<String>,
    val tools: List<JsonObject>,
    val requiresAuthorization: Boolean,
    val unknownFields: JsonObject,
    val unknownCommonOptions: JsonObject,
)

data class AndroidMcpServerConfigIssue(val index: Int, val reason: String)

data class AndroidMcpServerConfigDecodeResult(
    val records: List<AndroidMcpServerConfigRecord>,
    val issues: List<AndroidMcpServerConfigIssue>,
)

/** Reads Android's sealed `sse` / `streamable_http` server records without importing secrets. */
object AndroidMcpServerConfigJsonDecoder {
    fun decode(json: String): AndroidMcpServerConfigDecodeResult {
        val array = runCatching { Json.parseToJsonElement(json).jsonArray }.getOrNull()
            ?: return AndroidMcpServerConfigDecodeResult(emptyList(), listOf(AndroidMcpServerConfigIssue(-1, "MCP server list is invalid")))
        val records = mutableListOf<AndroidMcpServerConfigRecord>()
        val issues = mutableListOf<AndroidMcpServerConfigIssue>()
        array.forEachIndexed { index, element ->
            val record = runCatching { decodeRecord(element.jsonObject) }.getOrNull()
            if (record == null) issues += AndroidMcpServerConfigIssue(index, "MCP server record is invalid") else records += record
        }
        return AndroidMcpServerConfigDecodeResult(records, issues)
    }

    private fun decodeRecord(server: JsonObject): AndroidMcpServerConfigRecord? {
        val type = server.string("type") ?: return null
        val transport = when (type) {
            "sse", "me.rerere.rikkahub.data.mcp.McpServerConfig.SseTransportServer" -> McpHttpTransport.SSE
            "streamable_http", "me.rerere.rikkahub.data.mcp.McpServerConfig.StreamableHTTPServer" -> McpHttpTransport.STREAMABLE_HTTP
            else -> return null
        }
        val id = server.string("id")?.takeIf(String::isNotBlank) ?: return null
        val url = server.string("url")?.takeIf(::isHttpUrl) ?: return null
        val options = server["commonOptions"] as? JsonObject ?: JsonObject(emptyMap())
        val headers = options["headers"] as? JsonArray ?: JsonArray(emptyList())
        val headerNames = (headers.mapNotNull { header ->
            (header as? JsonArray)?.getOrNull(0)?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
        } + (server[REDACTED_HEADER_NAMES] as? JsonArray).orEmpty().mapNotNull {
            it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank)
        }).distinct()
        val tools = (options["tools"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .map { removeSensitiveFields(it).jsonObject }
        val oauth = options["oauth"] as? JsonObject
        val oauthEnabled = oauth?.get("enabled")?.jsonPrimitive?.booleanOrNull == true
        val hasAuthHeader = headerNames.any(::isSensitiveField)
        return AndroidMcpServerConfigRecord(
            id = id,
            name = options.string("name").orEmpty(),
            url = url,
            transport = transport,
            enabled = options["enable"]?.jsonPrimitive?.booleanOrNull ?: true,
            headerNames = headerNames,
            tools = tools,
            requiresAuthorization = oauthEnabled || hasAuthHeader || oauth?.keys?.any(::isSensitiveField) == true ||
                server[AUTHORIZATION_REQUIRED]?.jsonPrimitive?.booleanOrNull == true,
            unknownFields = removeSensitiveFields(JsonObject(server.filterKeys { it !in SERVER_FIELDS })).jsonObject,
            unknownCommonOptions = removeSensitiveFields(JsonObject(options.filterKeys { it !in COMMON_OPTION_FIELDS })).jsonObject,
        )
    }

    private fun JsonObject.string(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

    private fun isHttpUrl(value: String): Boolean {
        if (!value.startsWith("https://", ignoreCase = true) && !value.startsWith("http://", ignoreCase = true)) return false
        val authority = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank() || '@' in authority) return false
        val query = value.substringAfter('?', "").substringBefore('#')
        return query.split('&').none { parameter ->
            parameter.substringBefore('=').let(::isSensitiveField)
        }
    }

    private fun removeSensitiveFields(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.filterKeysNotSensitive().mapValues { (_, value) -> removeSensitiveFields(value) })
        is JsonArray -> JsonArray(element.map(::removeSensitiveFields))
        else -> element
    }

    private fun JsonObject.filterKeysNotSensitive(): Map<String, JsonElement> = filterKeys { !isSensitiveField(it) }

    private fun isSensitiveField(name: String): Boolean {
        val key = name.lowercase().filter(Char::isLetterOrDigit)
        return listOf("authorization", "credential", "password", "secret", "token", "apikey", "accesskey").any(key::contains)
    }

    private val SERVER_FIELDS = setOf("type", "id", "commonOptions", "url", REDACTED_HEADER_NAMES, AUTHORIZATION_REQUIRED)
    private val COMMON_OPTION_FIELDS = setOf("enable", "name", "headers", "tools", "oauth")
    internal const val REDACTED_HEADER_NAMES = "redactedHeaderNames"
    internal const val AUTHORIZATION_REQUIRED = "authorizationRequired"
}
