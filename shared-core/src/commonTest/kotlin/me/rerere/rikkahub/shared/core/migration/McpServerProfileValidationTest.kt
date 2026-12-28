package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.JsonObject
import me.rerere.rikkahub.shared.core.tools.McpHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class McpServerProfileValidationTest {
    private val existing = listOf(
        AndroidMcpServerConfigRecord(
            id = "existing",
            name = "Existing server",
            url = "https://mcp.example.test/rpc",
            transport = McpHttpTransport.STREAMABLE_HTTP,
            enabled = true,
            headerNames = listOf("Authorization"),
            tools = emptyList(),
            requiresAuthorization = true,
            unknownFields = JsonObject(emptyMap()),
            unknownCommonOptions = JsonObject(emptyMap()),
        ),
    )

    @Test
    fun acceptsHttpEndpointsWithoutCredentialsOrSecretQueryParameters() {
        assertNull(validateMcpServerProfile("Local tools", "http://127.0.0.1:8080/mcp", existing))
        assertNull(validateMcpServerProfile("Existing server", "https://mcp.example.test/rpc", existing, editingId = "existing"))
    }

    @Test
    fun rejectsBlankNameMalformedAuthorityAndEmbeddedCredentials() {
        assertEquals("请输入服务器名称。", validateMcpServerProfile(" ", "https://mcp.example.test", existing))
        assertEquals("请输入有效的 HTTP 或 HTTPS 地址。", validateMcpServerProfile("Tools", "ftp://mcp.example.test", existing))
        assertEquals("服务器地址不能包含账号或密码。", validateMcpServerProfile("Tools", "https://user:pass@mcp.example.test/rpc", existing))
    }

    @Test
    fun rejectsCredentialQueryParametersAndDuplicateEndpoint() {
        assertEquals("请移除地址中的密钥或授权参数。", validateMcpServerProfile("Tools", "https://mcp.example.test/rpc?access_token=x", existing))
        assertEquals("请移除地址中的密钥或授权参数。", validateMcpServerProfile("Tools", "https://mcp.example.test/rpc?api_key=x", existing))
        assertEquals("请移除地址中的密钥或授权参数。", validateMcpServerProfile("Tools", "https://mcp.example.test/rpc#access_token=x", existing))
        assertEquals("此服务器地址已添加。", validateMcpServerProfile("Copy", "HTTPS://MCP.EXAMPLE.TEST/RPC", existing))
    }
}
