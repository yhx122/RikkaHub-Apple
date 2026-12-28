package me.rerere.rikkahub.shared.core.tools

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigJsonDecoder
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpServerCredentialResolverTest {
    @Test
    fun headerCredentialNamesAndValuesRejectInjectionAndInvalidNames() {
        assertEquals("header:authorization", McpServerCredentialNames.header("Authorization"))
        assertTrue(McpServerCredentialNames.isValidHeaderName("X-Request-Id"))
        assertFalse(McpServerCredentialNames.isValidHeaderName("X Bad"))
        assertFalse(McpServerCredentialNames.isValidHeaderName("X-Token\r\nInjected"))
        assertTrue(McpServerCredentialNames.isValidHeaderValue("Bearer sample-value"))
        assertFalse(McpServerCredentialNames.isValidHeaderValue("  "))
        assertFalse(McpServerCredentialNames.isValidHeaderValue("safe\r\nInjected: yes"))
    }

    @Test
    fun resolvesDeclaredHeadersFromVaultAndMapsTransport() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"mcp-a","url":"https://mcp.example/sse","commonOptions":{"headers":[["Authorization","discarded"],["X-Team","discarded"],["X-Empty","discarded"]]}}]""",
        ).records.single()
        val resolved = server.toMcpHttpServer(TestCredentialVault(mapOf(
            "header:authorization" to "Bearer vault-value",
            "header:x-team" to "red",
            "header:x-empty" to "   ",
        )))

        assertEquals(McpHttpTransport.SSE, resolved.transport)
        assertEquals("https://mcp.example/sse", resolved.url)
        assertEquals(mapOf("Authorization" to "Bearer vault-value", "X-Team" to "red"), resolved.headers)
        assertFalse(resolved.toString().contains("vault-value"))
        assertFalse(resolved.toString().contains("mcp.example"))
    }

    @Test
    fun mapsStreamableHttpAndOmitsMissingOrUnsafeVaultValues() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"mcp-b","url":"https://mcp.example/rpc","redactedHeaderNames":["X-Missing","X-Unsafe\nHeader"]}]""",
        ).records.single()
        val resolved = server.toMcpHttpServer(TestCredentialVault(mapOf(
            "header:x-unsafe\nheader" to "ignored",
        )))

        assertEquals(McpHttpTransport.STREAMABLE_HTTP, resolved.transport)
        assertTrue(resolved.headers.isEmpty())
    }

    private class TestCredentialVault(private val values: Map<String, String>) : CredentialVault {
        override fun getSecret(providerId: String, credentialName: String): String? = values[credentialName]
        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean = false
        override fun removeSecret(providerId: String, credentialName: String): Boolean = false
    }
}
