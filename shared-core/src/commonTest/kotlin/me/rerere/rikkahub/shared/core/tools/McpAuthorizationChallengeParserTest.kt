package me.rerere.rikkahub.shared.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class McpAuthorizationChallengeParserTest {
    @Test
    fun extractsOnlySafeHttpsAuthorizationMetadataHints() {
        val hints = parseMcpAuthorizationChallenge(
            "Bearer realm=\"mcp\", error=\"invalid_token\", " +
                "resource_metadata=\"https://auth.example.test/.well-known/oauth-protected-resource\", " +
                "authorization_server=\"https://login.example.test\"",
        )

        assertEquals("https://auth.example.test/.well-known/oauth-protected-resource", hints?.resourceMetadataUrl)
        assertEquals(listOf("https://login.example.test"), hints?.authorizationServerUrls)
    }

    @Test
    fun rejectsInsecureLocalCredentialBearingAndMalformedHints() {
        assertNull(parseMcpAuthorizationChallenge("Bearer resource_metadata=\"http://auth.example.test/metadata\""))
        assertNull(parseMcpAuthorizationChallenge("Bearer resource_metadata=\"https://127.0.0.1/metadata\""))
        assertNull(parseMcpAuthorizationChallenge("Bearer resource_metadata=\"https://user:pass@auth.example.test/metadata\""))
        assertNull(parseMcpAuthorizationChallenge("Bearer resource_metadata=\"https://localhost/metadata\""))
        assertNull(parseMcpAuthorizationChallenge("Bearer resource_metadata=\"javascript:alert(1)\""))
    }

    @Test
    fun acceptsAuthorizationServerListAndIgnoresUntrustedEntries() {
        val hints = parseMcpAuthorizationChallenge(
            "Bearer authorization_servers=\"https://login.example.test, http://bad.example.test, https://192.168.1.5\"",
        )

        assertEquals(listOf("https://login.example.test"), hints?.authorizationServerUrls)
        assertNull(parseMcpAuthorizationChallenge("Basic realm=\"private\""))
    }

    @Test
    fun duplicateAuthorizationHintsKeepTheFirstValue() {
        val hints = parseMcpAuthorizationChallenge(
            "Bearer resource_metadata=\"https://first.example.test/metadata\", " +
                "resource_metadata=\"https://second.example.test/metadata\"",
        )

        assertEquals("https://first.example.test/metadata", hints?.resourceMetadataUrl)
    }

    @Test
    fun registryKeepsHintsScopedByServerAndClearsInvalidOrReplacedChallenges() {
        McpAuthorizationChallengeRegistry.record(
            "mcp-one",
            "Bearer resource_metadata=\"https://auth.example.test/metadata\"",
        )
        McpAuthorizationChallengeRegistry.record(
            "mcp-two",
            "Bearer authorization_server=\"https://login.example.test\"",
        )

        assertEquals("https://auth.example.test/metadata", McpAuthorizationChallengeRegistry.challenges.value["mcp-one"]?.resourceMetadataUrl)
        assertEquals(listOf("https://login.example.test"), McpAuthorizationChallengeRegistry.challenges.value["mcp-two"]?.authorizationServerUrls)

        McpAuthorizationChallengeRegistry.record("mcp-one", "Bearer realm=\"no OAuth metadata\"")
        assertNull(McpAuthorizationChallengeRegistry.challenges.value["mcp-one"])
        assertEquals(listOf("https://login.example.test"), McpAuthorizationChallengeRegistry.challenges.value["mcp-two"]?.authorizationServerUrls)

        McpAuthorizationChallengeRegistry.clear("mcp-two")
        assertNull(McpAuthorizationChallengeRegistry.challenges.value["mcp-two"])
    }
}
