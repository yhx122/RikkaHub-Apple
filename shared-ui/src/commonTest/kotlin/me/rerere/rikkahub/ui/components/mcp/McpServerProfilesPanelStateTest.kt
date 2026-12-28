package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigJsonDecoder
import kotlin.test.Test
import kotlin.test.assertEquals

class McpServerProfilesPanelStateTest {
    @Test
    fun reportsMissingImportedHeadersAndReadyCredentialStateWithoutExposingValues() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization","X-Tenant"],"authorizationRequired":true}]""",
        ).records.single()

        val missing = mcpAuthenticationStatus(server, setOf("authorization"))
        assertEquals(McpAuthenticationState.MISSING_HEADER_CREDENTIALS, missing.state)
        assertEquals(listOf("X-Tenant"), missing.missingHeaderNames)
        assertEquals(
            McpAuthenticationState.READY,
            mcpAuthenticationStatus(server, setOf("authorization", "x-tenant")).state,
        )
    }

    @Test
    fun reportsOauthReauthorizationAndNoAuthSeparately() {
        val importedOAuth = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"oauth","url":"https://mcp.example/sse","authorizationRequired":true}]""",
        ).records.single()
        val publicServer = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"public","url":"https://mcp.example/public"}]""",
        ).records.single()

        assertEquals(McpAuthenticationState.REAUTHENTICATION_REQUIRED, mcpAuthenticationStatus(importedOAuth, emptySet()).state)
        assertEquals(McpAuthenticationState.NOT_REQUIRED, mcpAuthenticationStatus(publicServer, emptySet()).state)
        assertEquals("导入的授权令牌已移除，请重新配置认证", McpAuthenticationState.REAUTHENTICATION_REQUIRED.label())
    }

    @Test
    fun connectionResultsContainOnlySafeStatusAndToolCount() {
        assertEquals(
            "连接成功，发现 3 个工具；未执行任何工具。",
            McpProfileConnectionTestResult.Connected(3).label(),
        )
        assertEquals("认证失败；请检查密钥并重试。", McpProfileConnectionTestResult.AuthenticationRequired.label())
        assertEquals("连接失败；请检查服务器地址和网络后重试。", McpProfileConnectionTestResult.Failed.label())
    }
}
