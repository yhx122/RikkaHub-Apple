package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord

enum class McpAuthenticationState {
    NOT_REQUIRED,
    READY,
    MISSING_HEADER_CREDENTIALS,
    REAUTHENTICATION_REQUIRED,
}

data class McpAuthenticationStatus(
    val state: McpAuthenticationState,
    val missingHeaderNames: List<String> = emptyList(),
)

/** Classifies imported and locally configured MCP credentials without carrying any secret values. */
fun mcpAuthenticationStatus(
    server: AndroidMcpServerConfigRecord,
    storedHeaderNames: Set<String>,
): McpAuthenticationStatus {
    val stored = storedHeaderNames.mapTo(mutableSetOf()) { it.lowercase() }
    val missing = server.headerNames.filterNot { it.lowercase() in stored }
    if (missing.isNotEmpty()) return McpAuthenticationStatus(McpAuthenticationState.MISSING_HEADER_CREDENTIALS, missing)
    if (server.requiresAuthorization && server.headerNames.isEmpty()) {
        return McpAuthenticationStatus(McpAuthenticationState.REAUTHENTICATION_REQUIRED)
    }
    return McpAuthenticationStatus(
        if (server.requiresAuthorization || server.headerNames.isNotEmpty()) McpAuthenticationState.READY
        else McpAuthenticationState.NOT_REQUIRED,
    )
}

fun McpAuthenticationState.label(): String = when (this) {
    McpAuthenticationState.NOT_REQUIRED -> "无需认证"
    McpAuthenticationState.READY -> "认证信息已配置"
    McpAuthenticationState.MISSING_HEADER_CREDENTIALS -> "部分请求头密钥缺失"
    McpAuthenticationState.REAUTHENTICATION_REQUIRED -> "导入的授权令牌已移除，请重新配置认证"
}
