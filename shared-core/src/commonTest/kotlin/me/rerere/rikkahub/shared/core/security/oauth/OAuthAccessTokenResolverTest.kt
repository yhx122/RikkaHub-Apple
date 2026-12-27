package me.rerere.rikkahub.shared.core.security.oauth

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.provider.OAuthClientConfig
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OAuthAccessTokenResolverTest {
    @Test
    fun validTokenDoesNotRefresh() = runTest {
        val vault = FakeVault(mapOf(
            key(OAuthCredentialVaultStore.ACCESS_TOKEN) to "valid-access",
            key(OAuthCredentialVaultStore.EXPIRES_AT) to "2000",
            key(OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh",
        ))
        var requests = 0
        val client = HttpClient(MockEngine { requests++; error("valid token must not refresh") })
        try {
            assertEquals("valid-access", OAuthAccessTokenResolver(client, vault) { 1_000L }.resolve("provider", config()))
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun legacyRelativeExpiryIsRefreshedBecauseItsIssueTimeWasNotStored() = runTest {
        val vault = FakeVault(mapOf(
            key(OAuthCredentialVaultStore.ACCESS_TOKEN) to "legacy-access",
            key(OAuthCredentialVaultStore.EXPIRES_IN) to "3600",
            key(OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-old",
        ))
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"fresh-access","expires_in":3600}""")
        })
        try {
            assertEquals("fresh-access", OAuthAccessTokenResolver(client, vault) { 1_000L }.resolve("provider", config()))
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun expiredTokenRefreshesOnceAndRotatesStoredRefreshToken() = runTest {
        val vault = FakeVault(mapOf(
            key(OAuthCredentialVaultStore.ACCESS_TOKEN) to "expired-access",
            key(OAuthCredentialVaultStore.EXPIRES_AT) to "999",
            key(OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-old",
            key(OAuthAccessTokenResolver.CLIENT_SECRET_CREDENTIAL) to "private-client-secret",
        ))
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            val form = (request.body as TextContent).text
            assertTrue(form.contains("grant_type=refresh_token"))
            assertTrue(form.contains("refresh_token=refresh-old"))
            assertTrue(form.contains("client_secret=private-client-secret"))
            respond(
                """{"access_token":"access-new","refresh_token":"refresh-new","expires_in":3600}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val resolver = OAuthAccessTokenResolver(client, vault) { 1_000L }
            val first = async { resolver.resolve("provider", config()) }
            val second = async { resolver.resolve("provider", config()) }
            assertEquals("access-new", first.await())
            assertEquals("access-new", second.await())
            assertEquals(1, requests)
            assertEquals("refresh-new", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
            assertEquals("3601000", vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))
        } finally { client.close() }
    }

    @Test
    fun refreshFailureIsContentFreeAndDoesNotChangeOldCredentials() = runTest {
        val vault = FakeVault(mapOf(
            key(OAuthCredentialVaultStore.ACCESS_TOKEN) to "expired-access",
            key(OAuthCredentialVaultStore.EXPIRES_AT) to "999",
            key(OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-old",
        ))
        var refreshBody = ""
        val client = HttpClient(MockEngine {
            refreshBody = (it.body as TextContent).text
            respond("token endpoint private body", HttpStatusCode.Unauthorized)
        })
        try {
            val error = assertFailsWith<OAuthAccessTokenRefreshException> {
                OAuthAccessTokenResolver(client, vault) { 1_000L }.resolve("provider", config())
            }
            assertEquals(401, error.statusCode)
            assertTrue(!error.message.orEmpty().contains("private"))
            assertTrue(!refreshBody.contains("client_secret"))
            assertEquals("expired-access", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
            assertEquals("refresh-old", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
            assertEquals("999", vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))
        } finally { client.close() }
    }

    private fun config() = OAuthClientConfig(
        authorizationEndpoint = "https://auth.test/authorize",
        tokenEndpoint = "https://auth.test/token",
        clientId = "public-client",
        redirectUri = "rikkahub://oauth/callback",
    )

    private fun key(name: String) = "provider" to name

    private class FakeVault(initial: Map<Pair<String, String>, String>) : CredentialVault {
        private val values = initial.toMutableMap()
        override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
            values[providerId to credentialName] = value
            return true
        }
        override fun removeSecret(providerId: String, credentialName: String): Boolean {
            values.remove(providerId to credentialName)
            return true
        }
    }
}
