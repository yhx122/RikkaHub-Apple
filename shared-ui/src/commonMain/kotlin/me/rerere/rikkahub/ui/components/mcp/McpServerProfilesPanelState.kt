package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.tools.McpServerCredentialNames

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

sealed interface McpProfileConnectionTestResult {
    data class Connected(val toolCount: Int) : McpProfileConnectionTestResult
    data object AuthenticationRequired : McpProfileConnectionTestResult
    data object Failed : McpProfileConnectionTestResult
}

fun McpProfileConnectionTestResult.label(): String = when (this) {
    is McpProfileConnectionTestResult.Connected -> "连接成功，发现 $toolCount 个工具；未执行任何工具。"
    McpProfileConnectionTestResult.AuthenticationRequired -> "认证失败；请检查密钥并重试。"
    McpProfileConnectionTestResult.Failed -> "连接失败；请检查服务器地址和网络后重试。"
}

enum class McpHeaderCredentialRemovalResult {
    REMOVED,
    VAULT_REMOVAL_FAILED,
    PROFILE_SAVE_FAILED,
    ROLLBACK_FAILED,
}

/** Keeps a stored secret if removing its visible profile header name cannot be persisted. */
fun removeMcpHeaderCredential(
    server: AndroidMcpServerConfigRecord,
    headerName: String,
    credentialVault: CredentialVault,
    onSave: (AndroidMcpServerConfigRecord) -> Boolean,
): McpHeaderCredentialRemovalResult {
    val credentialName = McpServerCredentialNames.header(headerName)
    val previous = credentialVault.getSecret(server.id, credentialName)
    val removed = credentialVault.removeSecret(server.id, credentialName)
    if (!removed && credentialVault.getSecret(server.id, credentialName) != null) {
        return McpHeaderCredentialRemovalResult.VAULT_REMOVAL_FAILED
    }

    if (onSave(server.copy(headerNames = server.headerNames - headerName))) {
        return McpHeaderCredentialRemovalResult.REMOVED
    }

    if (previous != null && !credentialVault.setSecret(server.id, credentialName, previous)) {
        return McpHeaderCredentialRemovalResult.ROLLBACK_FAILED
    }
    return McpHeaderCredentialRemovalResult.PROFILE_SAVE_FAILED
}
