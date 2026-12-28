package me.rerere.rikkahub.shared.core.tools

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Stable per-server vault key for one configured MCP header. Header values never enter catalog JSON. */
object McpServerCredentialNames {
    fun header(headerName: String): String = "header:${headerName.lowercase()}"
}

/** Resolves non-secret server metadata and vault-backed headers into an in-memory HTTP config. */
fun AndroidMcpServerConfigRecord.toMcpHttpServer(vault: CredentialVault): McpHttpServer {
    val resolvedHeaders = headerNames.mapNotNull { name ->
        if (!isSafeMcpHeaderName(name)) return@mapNotNull null
        val value = vault.getSecret(id, McpServerCredentialNames.header(name))
            ?.takeIf(String::isNotBlank)
            ?.takeIf(::isSafeMcpHeaderValue)
            ?: return@mapNotNull null
        name to value
    }.toMap()
    return McpHttpServer(
        url = url,
        transport = transport,
        headers = resolvedHeaders,
    )
}

private fun isSafeMcpHeaderName(name: String): Boolean = name.isNotEmpty() && name.all { character ->
    character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
        character in "!#$%&'*+-.^_`|~"
}

private fun isSafeMcpHeaderValue(value: String): Boolean = value.none { character ->
    character.code < 0x20 || character.code == 0x7f
}
