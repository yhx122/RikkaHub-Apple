package me.rerere.rikkahub.shared.core.tools

import io.ktor.http.Url
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Safe, display-only OAuth hints advertised by an MCP server's WWW-Authenticate challenge. */
data class McpAuthorizationChallengeHints(
    val resourceMetadataUrl: String? = null,
    val authorizationServerUrls: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = resourceMetadataUrl == null && authorizationServerUrls.isEmpty()
}

/**
 * Reads RFC 9728 resource metadata hints and common authorization-server hint extensions.
 * Returned URLs are never fetched or opened here. In particular, callers must not forward the
 * MCP request's credentials to any URL from this untrusted header.
 */
fun parseMcpAuthorizationChallenge(header: String?): McpAuthorizationChallengeHints? {
    if (header.isNullOrBlank() || header.length > MAX_CHALLENGE_LENGTH) return null
    val trimmed = header.trim()
    val separator = trimmed.indexOfAny(charArrayOf(' ', '\t'))
    if (separator <= 0 || !trimmed.substring(0, separator).equals("Bearer", ignoreCase = true)) return null

    val parameters = parseChallengeParameters(trimmed.substring(separator + 1)) ?: return null
    val metadata = parameters["resource_metadata"]
        ?.let(::safeAuthorizationHintUrl)
    val authorizationServers = sequenceOf("authorization_server", "authorization_servers")
        .flatMap { key -> parameters[key].orEmpty().split(',').asSequence() }
        .mapNotNull { safeAuthorizationHintUrl(it.trim()) }
        .distinct()
        .take(MAX_AUTHORIZATION_SERVERS)
        .toList()
    return McpAuthorizationChallengeHints(metadata, authorizationServers).takeUnless { it.isEmpty }
}

/** Ephemeral, secret-free bridge from the HTTP boundary to the MCP profile status UI. */
object McpAuthorizationChallengeRegistry {
    private val state = MutableStateFlow<Map<String, McpAuthorizationChallengeHints>>(emptyMap())
    val challenges: StateFlow<Map<String, McpAuthorizationChallengeHints>> = state.asStateFlow()

    /** Replaces or clears the previous hint for this server after an HTTP 401 response. */
    fun record(serverId: String, wwwAuthenticate: String?) {
        if (serverId.isBlank()) return
        val parsed = parseMcpAuthorizationChallenge(wwwAuthenticate)
        state.update { current ->
            val withoutServer = current - serverId
            if (parsed == null) withoutServer
            else (withoutServer + (serverId to parsed)).let { updated ->
                if (updated.size <= MAX_RECORDED_SERVERS) updated
                else updated.keys.firstOrNull { it != serverId }?.let { updated - it } ?: updated
            }
        }
    }

    fun clear(serverId: String) {
        if (serverId.isNotBlank()) state.update { it - serverId }
    }
}

private fun parseChallengeParameters(raw: String): Map<String, String>? {
    val segments = mutableListOf<String>()
    var quoted = false
    var escaped = false
    var start = 0
    for (index in raw.indices) {
        val char = raw[index]
        if (escaped) {
            escaped = false
            continue
        }
        if (quoted && char == '\\') {
            escaped = true
            continue
        }
        if (char == '"') quoted = !quoted
        if (char == ',' && !quoted) {
            segments += raw.substring(start, index)
            start = index + 1
        }
    }
    if (quoted || escaped) return null
    segments += raw.substring(start)

    val result = mutableMapOf<String, String>()
    for (segment in segments) {
        val equals = segment.indexOf('=')
        if (equals <= 0) continue
        val name = segment.substring(0, equals).trim().lowercase()
        if (name !in SUPPORTED_HINT_PARAMETERS) continue
        val rawValue = segment.substring(equals + 1).trim()
        val value = if (rawValue.startsWith('"') && rawValue.endsWith('"') && rawValue.length >= 2) {
            unescapeQuoted(rawValue.substring(1, rawValue.length - 1)) ?: continue
        } else rawValue.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) } ?: continue
        if (value.length <= MAX_HINT_VALUE_LENGTH && name !in result) result[name] = value
    }
    return result
}

private fun unescapeQuoted(value: String): String? {
    val output = StringBuilder(value.length)
    var escaped = false
    for (char in value) {
        if (escaped) {
            output.append(char)
            escaped = false
        } else if (char == '\\') {
            escaped = true
        } else {
            if (char.code < 0x20 || char.code == 0x7f) return null
            output.append(char)
        }
    }
    return output.toString().takeUnless { escaped }
}

/** Restricts hints to non-credential-bearing public HTTPS hostnames; no DNS lookup is performed. */
private fun safeAuthorizationHintUrl(value: String): String? {
    if (value.isBlank() || value.any { it.code < 0x21 || it.code == 0x7f } || '?' in value || '#' in value) return null
    val parsed = runCatching { Url(value) }.getOrNull() ?: return null
    val authority = value.substringAfter("://", "").substringBefore('/')
    if (parsed.protocol.name != "https" || parsed.host.isBlank() ||
        '@' in authority || parsed.user != null || parsed.password != null || parsed.fragment.isNotEmpty() ||
        !parsed.parameters.isEmpty()
    ) return null

    val host = parsed.host.lowercase().trimEnd('.')
    if (!host.contains('.') || host == "localhost" || host.endsWith(".localhost") ||
        host.endsWith(".local") || host.endsWith(".internal") ||
        host.any { !(it.isLetterOrDigit() || it == '.' || it == '-') } ||
        host.split('.').any { it.isBlank() || it.startsWith('-') || it.endsWith('-') } ||
        host.all { it.isDigit() || it == '.' } || host.split('.').any { it.startsWith("0x") }
    ) return null
    if (isUnsafeIpv4Literal(host)) return null
    return parsed.toString()
}

private fun isUnsafeIpv4Literal(host: String): Boolean {
    val labels = host.split('.')
    if (labels.size != 4 || labels.any { it.toIntOrNull() == null }) return false
    val octets = labels.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 } ?: return true }
    val first = octets[0]
    val second = octets[1]
    return first == 0 || first == 10 || first == 127 ||
        (first == 169 && second == 254) || (first == 172 && second in 16..31) ||
        (first == 192 && second == 168) || (first == 100 && second in 64..127) || first >= 224
}

private val SUPPORTED_HINT_PARAMETERS = setOf("resource_metadata", "authorization_server", "authorization_servers")
private const val MAX_CHALLENGE_LENGTH = 8 * 1024
private const val MAX_HINT_VALUE_LENGTH = 2 * 1024
private const val MAX_AUTHORIZATION_SERVERS = 8
private const val MAX_RECORDED_SERVERS = 32
