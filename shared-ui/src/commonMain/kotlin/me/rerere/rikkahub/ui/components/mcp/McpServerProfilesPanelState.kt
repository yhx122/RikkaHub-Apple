package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.tools.McpServerCredentialNames
import me.rerere.rikkahub.shared.core.tools.McpAuthorizationChallengeHints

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

/** Offers credential repair both for known missing headers and server-reported authentication failures. */
fun shouldOfferMcpCredentialRepair(
    authentication: McpAuthenticationStatus,
    connectionResult: McpProfileConnectionTestResult?,
): Boolean = authentication.state == McpAuthenticationState.MISSING_HEADER_CREDENTIALS ||
    authentication.state == McpAuthenticationState.REAUTHENTICATION_REQUIRED ||
    connectionResult is McpProfileConnectionTestResult.AuthenticationRequired ||
    connectionResult is McpProfileConnectionTestResult.AuthenticationChallenge

sealed interface McpProfileConnectionTestResult {
    data class Connected(val toolCount: Int) : McpProfileConnectionTestResult
    data object AuthenticationRequired : McpProfileConnectionTestResult
    data class AuthenticationChallenge(val authorizationHints: McpAuthorizationChallengeHints) : McpProfileConnectionTestResult
    data object Failed : McpProfileConnectionTestResult
}

fun McpProfileConnectionTestResult.label(): String = when (this) {
    is McpProfileConnectionTestResult.Connected -> "连接成功，发现 $toolCount 个工具；未执行任何工具。"
    McpProfileConnectionTestResult.AuthenticationRequired,
    is McpProfileConnectionTestResult.AuthenticationChallenge -> "认证失败；请检查密钥并重试。"
    McpProfileConnectionTestResult.Failed -> "连接失败；请检查服务器地址和网络后重试。"
}

/** Drops an old connection result when endpoint, transport, enabled state, or auth metadata changes. */
fun invalidateMcpConnectionResultAfterProfileSave(
    results: Map<String, McpProfileConnectionTestResult>,
    previous: AndroidMcpServerConfigRecord?,
    updated: AndroidMcpServerConfigRecord,
): Map<String, McpProfileConnectionTestResult> {
    val changed = previous == null || previous.url != updated.url || previous.transport != updated.transport ||
        previous.enabled != updated.enabled || previous.headerNames != updated.headerNames ||
        previous.requiresAuthorization != updated.requiresAuthorization
    return if (changed) results - updated.id else results
}

/** Drops an in-flight result if profile metadata or stored header credentials changed meanwhile. */
fun isCurrentMcpConnectionTestResult(
    tested: AndroidMcpServerConfigRecord,
    current: AndroidMcpServerConfigRecord?,
    testedCredentialsRevision: Int,
    currentCredentialsRevision: Int,
): Boolean = current != null && tested.id == current.id && tested.url == current.url &&
    tested.transport == current.transport && tested.enabled == current.enabled &&
    tested.headerNames == current.headerNames && tested.requiresAuthorization == current.requiresAuthorization &&
    testedCredentialsRevision == currentCredentialsRevision

/** A failed initial listing can be retried; loaded empty results are final and need no retry affordance. */
fun shouldOfferMcpBrowserRetry(loading: Boolean, hasLoadedResult: Boolean, error: String?): Boolean =
    !loading && !hasLoadedResult && !error.isNullOrBlank()

/** Loaded MCP catalogs are snapshots and need an explicit user action to observe server updates. */
fun canRefreshMcpCatalog(loading: Boolean): Boolean = !loading

/** Browsing uses the live server session and must stay unavailable while a profile is disabled. */
fun canBrowseMcpServer(enabled: Boolean, busy: Boolean): Boolean = enabled && !busy

data class McpPromptPreviewRequest(
    val promptName: String,
    val arguments: Map<String, String>,
    val revision: Int,
)

/** Prevents a slow preview response from replacing the preview for a newer prompt or argument set. */
fun isCurrentMcpPromptPreviewRequest(
    request: McpPromptPreviewRequest,
    selectedPromptName: String?,
    currentArguments: Map<String, String>,
    currentRevision: Int,
): Boolean = request.revision == currentRevision && request.promptName == selectedPromptName && request.arguments == currentArguments

/** A failed resource read can be retried in place without reloading the resource catalog. */
fun shouldOfferMcpResourceReadRetry(
    loading: Boolean,
    selectedUri: String?,
    hasLoadedContents: Boolean,
    error: String?,
): Boolean = !loading && !selectedUri.isNullOrBlank() && !hasLoadedContents && !error.isNullOrBlank()

data class McpResourceReadRequest(
    val uri: String,
    val revision: Int,
)

/** Prevents a slow resource read from replacing content for a newer selection or retry. */
fun isCurrentMcpResourceReadRequest(
    request: McpResourceReadRequest,
    selectedUri: String?,
    currentRevision: Int,
): Boolean = request.revision == currentRevision && request.uri == selectedUri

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

enum class McpHeaderCredentialSaveResult {
    SAVED,
    VAULT_SAVE_FAILED,
    PROFILE_SAVE_FAILED,
    ROLLBACK_FAILED,
}

enum class McpServerRemovalResult {
    REMOVED,
    CREDENTIAL_REMOVAL_FAILED,
    CATALOG_REMOVE_FAILED,
    ROLLBACK_FAILED,
}

/** Removes all known header secrets with the server record and restores them if any step fails. */
fun removeMcpServerWithCredentials(
    server: AndroidMcpServerConfigRecord,
    credentialVault: CredentialVault,
    onRemove: (String) -> Boolean,
): McpServerRemovalResult {
    val credentials = server.headerNames.distinctBy { it.lowercase() }.mapNotNull { headerName ->
        val credentialName = McpServerCredentialNames.header(headerName)
        credentialVault.getSecret(server.id, credentialName)?.let { credentialName to it }
    }
    val removed = mutableListOf<Pair<String, String>>()

    fun restoreRemoved(): Boolean {
        var restored = true
        removed.asReversed().forEach { (credentialName, value) ->
            if (!credentialVault.setSecret(server.id, credentialName, value)) restored = false
        }
        return restored
    }

    for ((credentialName, value) in credentials) {
        val removalSucceeded = credentialVault.removeSecret(server.id, credentialName)
        val stillPresent = credentialVault.getSecret(server.id, credentialName) != null
        if (!removalSucceeded && stillPresent) {
            return if (restoreRemoved()) McpServerRemovalResult.CREDENTIAL_REMOVAL_FAILED
            else McpServerRemovalResult.ROLLBACK_FAILED
        }
        if (!stillPresent) removed += credentialName to value
    }

    if (onRemove(server.id)) return McpServerRemovalResult.REMOVED
    return if (restoreRemoved()) McpServerRemovalResult.CATALOG_REMOVE_FAILED
    else McpServerRemovalResult.ROLLBACK_FAILED
}

/** Saves a vault secret and its visible profile name as one recoverable operation. */
fun saveMcpHeaderCredential(
    server: AndroidMcpServerConfigRecord,
    headerName: String,
    value: String,
    credentialVault: CredentialVault,
    onSave: (AndroidMcpServerConfigRecord) -> Boolean,
): McpHeaderCredentialSaveResult {
    val storedName = server.headerNames.firstOrNull { it.equals(headerName, ignoreCase = true) } ?: headerName
    val credentialName = McpServerCredentialNames.header(storedName)
    val previous = credentialVault.getSecret(server.id, credentialName)
    if (!credentialVault.setSecret(server.id, credentialName, value)) {
        return McpHeaderCredentialSaveResult.VAULT_SAVE_FAILED
    }

    val updated = server.copy(
        headerNames = if (server.headerNames.any { it.equals(headerName, ignoreCase = true) }) server.headerNames
        else server.headerNames + storedName,
        requiresAuthorization = true,
    )
    if (onSave(updated)) return McpHeaderCredentialSaveResult.SAVED

    val restored = if (previous == null) {
        val removed = credentialVault.removeSecret(server.id, credentialName)
        removed || credentialVault.getSecret(server.id, credentialName) == null
    } else {
        credentialVault.setSecret(server.id, credentialName, previous)
    }
    return if (restored) McpHeaderCredentialSaveResult.PROFILE_SAVE_FAILED
    else McpHeaderCredentialSaveResult.ROLLBACK_FAILED
}
