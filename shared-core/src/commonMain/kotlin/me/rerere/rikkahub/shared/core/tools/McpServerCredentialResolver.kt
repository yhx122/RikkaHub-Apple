package me.rerere.rikkahub.shared.core.tools

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Stable per-server vault key for one configured MCP header. Header values never enter catalog JSON. */
object McpServerCredentialNames {
    fun header(headerName: String): String = "header:${headerName.lowercase()}"

    fun isValidHeaderName(headerName: String): Boolean = headerName.isNotEmpty() && headerName.all { character ->
        character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
            character in "!#$%&'*+-.^_`|~"
    }

    fun isValidHeaderValue(value: String): Boolean = value.isNotBlank() && value.none { character ->
        character.code < 0x20 || character.code == 0x7f
    }
}

/** Resolves non-secret server metadata and vault-backed headers into an in-memory HTTP config. */
fun AndroidMcpServerConfigRecord.toMcpHttpServer(vault: CredentialVault): McpHttpServer {
    val resolvedHeaders = headerNames.mapNotNull { name ->
        if (!McpServerCredentialNames.isValidHeaderName(name)) return@mapNotNull null
        val value = vault.getSecret(id, McpServerCredentialNames.header(name))
            ?.takeIf(McpServerCredentialNames::isValidHeaderValue)
            ?: return@mapNotNull null
        name to value
    }.toMap()
    return McpHttpServer(
        url = url,
        transport = transport,
        headers = resolvedHeaders,
    )
}
