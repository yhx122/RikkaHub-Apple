package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.provider.OAuthClientConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpenAiCompatibleModelDiscoveryTest {
    @Test
    fun modelDiscoveryEndpointIsIdempotentForBaseAndAlreadySuffixedUrls() {
        assertEquals(
            "https://example.test/v1/models",
            profile().copy(baseUrl = "https://example.test/v1/chat/completions").modelDiscoveryEndpoint(),
        )
        assertEquals(
            "https://example.test/v1/models",
            profile().copy(protocol = ProviderProtocol.ANTHROPIC, baseUrl = "https://example.test/v1/models")
                .modelDiscoveryEndpoint(),
        )
        assertEquals(
            "https://example.test/v1beta/models",
            profile().copy(protocol = ProviderProtocol.GEMINI, baseUrl = "https://example.test/v1beta/models/")
                .modelDiscoveryEndpoint(),
        )
    }

    @Test
    fun modelDiscoveryKeepsProviderQueryParametersAfterEndpointPath() = runTest {
        var requestUrl = ""
        var apiVersion: String? = null
        val client = HttpClient(MockEngine { request ->
            requestUrl = request.url.toString()
            apiVersion = request.url.parameters["api-version"]
            respond("""{"data":[{"id":"deployment-model"}]}""")
        })
        try {
            val profile = profile().copy(baseUrl = "https://example.test/openai?api-version=2024-10-21")

            val models = OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap())).discover(profile)

            assertEquals("https://example.test/openai/models?api-version=2024-10-21", requestUrl)
            assertEquals("2024-10-21", apiVersion)
            assertEquals("deployment-model", models.single().id)
        } finally {
            client.close()
        }
    }

    @Test
    fun openAiDiscoveryRemovesClientOnlyFragmentFromConfiguredEndpoint() = runTest {
        var requestUrl = ""
        val client = HttpClient(MockEngine { request ->
            requestUrl = request.url.toString()
            respond("""{"data":[{"id":"deployment-model"}]}""")
        })
        try {
            val configured = profile().copy(
                baseUrl = "https://example.test/proxy/v1/chat/completions?tenant=team-a#local-only",
            )

            val models = OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap())).discover(configured)

            assertEquals("https://example.test/proxy/v1/models?tenant=team-a", requestUrl)
            assertEquals(listOf("deployment-model"), models.map { it.id })
        } finally {
            client.close()
        }
    }

    @Test
    fun anthropicOAuthDiscoveryRefreshesOnceOn401AndPersistsRotatedCredentials() = runTest {
        val profile = profile().copy(
            baseUrl = "https://example.test",
            protocol = ProviderProtocol.ANTHROPIC,
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mutableMapOf(
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN) to "rejected-access",
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.EXPIRES_AT) to "9999999999999",
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-old",
        )
        val authorizations = mutableListOf<String?>()
        var refreshCalls = 0
        val vault = object : CredentialVault {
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
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"refresh-new","expires_in":3600}""")
            } else {
                authorizations += request.headers[HttpHeaders.Authorization]
                respond("private-provider-body", HttpStatusCode.Unauthorized)
            }
        })
        try {
            val failure = assertFailsWith<ModelDiscoveryException> {
                OpenAiCompatibleModelDiscovery(client, vault).discover(profile)
            }

            assertEquals(401, failure.statusCode)
            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), authorizations)
            assertEquals(1, refreshCalls)
            assertEquals("fresh-access", values[profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN])
            assertEquals("refresh-new", values[profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN])
            assertFalse(failure.message.orEmpty().contains("fresh-access"))
            assertFalse(failure.message.orEmpty().contains("private-provider-body"))
        } finally {
            client.close()
        }
    }

    @Test
    fun openAiDiscoveryRejectsMissingDataAsInvalidResponse() = runTest {
        val client = HttpClient(MockEngine { respond("{}") })
        try {
            for (protocol in listOf(ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES)) {
                val failure = assertFailsWith<ModelDiscoveryException> {
                    OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap()))
                        .discover(profile().copy(protocol = protocol))
                }
                assertEquals(ModelDiscoveryProblem.INVALID_RESPONSE, failure.problem)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectedValidOAuthTokenRefreshesAndRetriesModelDiscovery() = runTest {
        val profile = profile().copy(
            baseUrl = "https://example.test/v1",
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mutableMapOf(
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN) to "rejected-access",
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.EXPIRES_AT) to "9999999999999",
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-old",
        )
        val authorizations = mutableListOf<String?>()
        var refreshCalls = 0
        val vault = object : CredentialVault {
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
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                assertTrue((request.body as TextContent).text.contains("refresh_token=refresh-old"))
                respond("""{"access_token":"fresh-access","refresh_token":"refresh-new","expires_in":3600}""")
            } else {
                authorizations.add(request.headers[HttpHeaders.Authorization])
                if (authorizations.size == 1) respond("", HttpStatusCode.Unauthorized)
                else respond("""{"data":[{"id":"model-after-refresh"}]}""")
            }
        })
        try {
            assertEquals("model-after-refresh", OpenAiCompatibleModelDiscovery(client, vault).discover(profile).single().id)
            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), authorizations)
            assertEquals(1, refreshCalls)
            assertEquals("refresh-new", values[profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN])
        } finally { client.close() }
    }

    @Test
    fun expiredOAuthTokenRefreshesBeforeModelDiscovery() = runTest {
        val profile = profile().copy(
            baseUrl = "https://example.test/v1",
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mutableMapOf(
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN) to "expired",
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.EXPIRES_AT) to "1",
            (profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-old",
        )
        var requests = 0
        var discoveryAuthorization: String? = null
        val vault = object : CredentialVault {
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
        val client = HttpClient(MockEngine { request ->
            requests++
            if (request.url.encodedPath == "/token") {
                assertTrue((request.body as TextContent).text.contains("refresh_token=refresh-old"))
                respond("""{"access_token":"fresh","refresh_token":"refresh-new","expires_in":3600}""")
            } else {
                discoveryAuthorization = request.headers[HttpHeaders.Authorization]
                respond("""{"data":[{"id":"model"}]}""")
            }
        })
        try {
            assertEquals("model", OpenAiCompatibleModelDiscovery(client, vault).discover(profile).single().id)
            assertEquals(2, requests)
            assertEquals("Bearer fresh", discoveryAuthorization)
            assertEquals("refresh-new", values[profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN])
        } finally { client.close() }
    }

    @Test
    fun discoversModelsAndUsesVaultCredentialWithoutLeakingIt() = runTest {
        var requestedUrl = ""
        var authorization: String? = null
        var customHeader: String? = null
        val client = HttpClient(MockEngine { request ->
            requestedUrl = request.url.toString()
            authorization = request.headers[HttpHeaders.Authorization]
            customHeader = request.headers["X-Tenant"]
            respond(
                content = """{"object":"list","data":[{"id":"model-a"},{"id":"model-b","name":"Friendly"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        val discovery = OpenAiCompatibleModelDiscovery(
            client,
            FakeVault(mapOf("apiKey" to "secret-value", "header:X-Tenant" to "tenant-value")),
        )

        val models = discovery.discover(profile().copy(customHeaderNames = listOf("X-Tenant")))

        assertTrue(requestedUrl.endsWith("/v1/models"))
        assertEquals("Bearer secret-value", authorization)
        assertEquals("tenant-value", customHeader)
        assertEquals(listOf(DiscoveredModel("model-a"), DiscoveredModel("model-b")), models)
        client.close()
    }

    @Test
    fun customAuthorizationHeaderOverridesGeneratedBearerWithoutDuplicatingIt() = runTest {
        var authorizations: List<String>? = null
        val client = HttpClient(MockEngine { request ->
            authorizations = request.headers.getAll(HttpHeaders.Authorization)
            respond("""{"data":[{"id":"custom-auth-model"}]}""")
        })
        try {
            val models = OpenAiCompatibleModelDiscovery(
                client,
                FakeVault(mapOf("apiKey" to "stored-api-key", "header:Authorization" to "Token custom-auth")),
            ).discover(profile().copy(customHeaderNames = listOf("Authorization")))

            assertEquals(listOf("Token custom-auth"), authorizations)
            assertEquals("custom-auth-model", models.single().id)
        } finally {
            client.close()
        }
    }

    @Test
    fun reportsOnlyStatusForHttpFailure() = runTest {
        val secret = "server-body-secret"
        val client = HttpClient(MockEngine {
            respond(secret, HttpStatusCode.Unauthorized)
        })
        val error = assertFailsWith<ModelDiscoveryException> {
            OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap())).discover(profile())
        }
        assertEquals(401, error.statusCode)
        assertFalse(error.message.orEmpty().contains(secret))
        client.close()
    }

    @Test
    fun wrapsNetworkFailureWithoutExposingUnderlyingDetails() = runTest {
        val privateDetail = "private-host-token-value"
        val client = HttpClient(MockEngine { throw IllegalStateException(privateDetail) })
        val error = assertFailsWith<ModelDiscoveryException> {
            OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap())).discover(profile())
        }
        assertEquals(ModelDiscoveryProblem.NETWORK_UNAVAILABLE, error.problem)
        assertFalse(error.message.orEmpty().contains(privateDetail))
        client.close()
    }

    @Test
    fun oauthProfileUsesBearerTokenInsteadOfApiKey() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer oauth-access", request.headers[HttpHeaders.Authorization])
            assertEquals(null, request.headers["x-api-key"])
            respond("""{"data":[{"id":"model"}]}""")
        })
        val profile = profile().copy(
            baseUrl = "https://example.test",
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val vault = FakeVault(mapOf(
            "apiKey" to "api-secret",
            me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN to "oauth-access",
        ))
        assertEquals("model", OpenAiCompatibleModelDiscovery(client, vault).discover(profile).single().id)
        client.close()
    }

    @Test
    fun geminiModelDiscoveryPrefersOAuthBearerOverApiKey() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer oauth-access", request.headers[HttpHeaders.Authorization])
            assertEquals(null, request.headers["x-goog-api-key"])
            respond("""{"models":[{"name":"models/gemini-test","supportedGenerationMethods":["generateContent"]}]}""")
        })
        val profile = profile().copy(
            baseUrl = "https://example.test",
            protocol = ProviderProtocol.GEMINI,
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val vault = FakeVault(mapOf(
            "apiKey" to "api-secret",
            me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.ACCESS_TOKEN to "oauth-access",
        ))
        assertEquals("gemini-test", OpenAiCompatibleModelDiscovery(client, vault).discover(profile).single().id)
        client.close()
    }

    @Test
    fun geminiDiscoveryRefreshesAfter401AndRetriesWithRotatedBearerOnce() = runTest {
        val profile = geminiOAuthProfile()
        val credentials = geminiOAuthCredentials(profile)
        val authorizations = mutableListOf<String?>()
        var modelCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                modelCalls++
                authorizations += request.headers[HttpHeaders.Authorization]
                assertEquals(null, request.headers["x-goog-api-key"])
                if (modelCalls == 1) respond("", HttpStatusCode.Unauthorized)
                else respond("""{"models":[{"name":"models/gemini-test","supportedGenerationMethods":["generateContent"]}]}""")
            }
        })
        try {
            assertEquals("gemini-test", OpenAiCompatibleModelDiscovery(client, credentials).discover(profile).single().id)
            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), authorizations)
            assertEquals(2, modelCalls)
            assertEquals(1, refreshCalls)
            assertEquals("rotated-refresh", credentials.values[profile.id to me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore.REFRESH_TOKEN])
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiDiscoveryRetryIsBoundedToOneOAuthRefresh() = runTest {
        val profile = geminiOAuthProfile()
        val credentials = geminiOAuthCredentials(profile)
        val authorizations = mutableListOf<String?>()
        var modelCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                modelCalls++
                authorizations += request.headers[HttpHeaders.Authorization]
                respond("private provider body", HttpStatusCode.Unauthorized)
            }
        })
        try {
            val failure = assertFailsWith<ModelDiscoveryException> {
                OpenAiCompatibleModelDiscovery(client, credentials).discover(profile)
            }

            assertEquals(401, failure.statusCode)
            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), authorizations)
            assertEquals(2, modelCalls)
            assertEquals(1, refreshCalls)
            assertFalse(failure.message.orEmpty().contains("private provider body"))
            assertFalse(failure.message.orEmpty().contains("rotated-refresh"))
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiDiscoveryNon401FailureDoesNotRefreshOrRetry() = runTest {
        val profile = geminiOAuthProfile()
        val credentials = geminiOAuthCredentials(profile)
        var modelCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                modelCalls++
                respond("private provider body", HttpStatusCode.InternalServerError)
            }
        })
        try {
            val failure = assertFailsWith<ModelDiscoveryException> {
                OpenAiCompatibleModelDiscovery(client, credentials).discover(profile)
            }

            assertEquals(500, failure.statusCode)
            assertEquals(1, modelCalls)
            assertEquals(0, refreshCalls)
            assertFalse(failure.message.orEmpty().contains("private provider body"))
        } finally {
            client.close()
        }
    }

    @Test
    fun malformedJsonReturnsContentFreeError() = runTest {
        val secret = "private response detail"
        val client = HttpClient(MockEngine { respond("not json: $secret") })
        val error = assertFailsWith<ModelDiscoveryException> {
            OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap())).discover(profile())
        }
        assertEquals(ModelDiscoveryProblem.INVALID_RESPONSE, error.problem)
        assertFalse(error.message.orEmpty().contains(secret))
        client.close()
    }

    @Test
    fun openAiDiscoveryRejectsSuccessfulResponsesWithoutModelList() = runTest {
        val client = HttpClient(MockEngine { respond("""{"object":"list"}""") })
        try {
            for (protocol in listOf(ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES)) {
                val failure = assertFailsWith<ModelDiscoveryException> {
                    OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap()))
                        .discover(profile().copy(protocol = protocol))
                }
                assertEquals(ModelDiscoveryProblem.INVALID_RESPONSE, failure.problem)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun nativeDiscoveryUsesHeaderAuthenticationAndFollowsOnlyOpaqueCursors() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals(null, request.headers[HttpHeaders.Authorization])
            when (request.url.encodedPath) {
                "/v1/models" -> {
                    assertEquals("fixture", request.headers["x-api-key"])
                    if (request.url.parameters["after_id"] == "a") respond("""{"data":[{"id":"b"}]}""")
                    else respond("""{"data":[{"id":"a","display_name":{"unexpected":"object"}}],"has_more":true,"last_id":"a"}""")
                }
                "/v1beta/models" -> {
                    assertEquals("fixture", request.headers["x-goog-api-key"])
                    assertEquals("100", request.url.parameters["pageSize"])
                    if (request.url.parameters["pageToken"] == "page two") respond("""{"models":[{"name":"models/b","displayName":"Friendly B","supportedGenerationMethods":["generateContent"]}]}""")
                    else respond("""{"models":[{"name":"models/a","displayName":{"unexpected":"object"},"supportedGenerationMethods":["generateContent"]},{"name":"models/embed","supportedGenerationMethods":["embedContent"]},{"name":"models/unknown"}],"nextPageToken":"page two"}""")
                }
                else -> error("Unexpected path")
            }
        })
        val discovery = OpenAiCompatibleModelDiscovery(client, FakeVault(mapOf("apiKey" to "fixture")))
        for (protocol in listOf(ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
            val results = discovery.discover(profile().copy(baseUrl = "https://example.test", protocol = protocol))
            assertEquals(listOf("a", "b"), results.map { it.id })
            assertEquals(if (protocol == ProviderProtocol.GEMINI) listOf("a", "Friendly B") else listOf("a", "b"), results.map { it.displayName })
        }
        client.close()
    }

    @Test
    fun skipsEntriesWithoutModelIdentifiersForAllProtocols() = runTest {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/models" -> respond("""{"data":[{}, {"id":"valid"}]}""")
                "/v1/models" -> respond("""{"data":[{}, {"id":"valid"}]}""")
                "/v1beta/models" -> respond("""{"models":[{}, {"name":"models/valid","supportedGenerationMethods":["generateContent"]}]}""")
                else -> error("Unexpected path")
            }
        })
        try {
            val discovery = OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap()))
            for (protocol in listOf(ProviderProtocol.OPENAI, ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
                assertEquals(
                    listOf("valid"),
                    discovery.discover(profile().copy(baseUrl = "https://example.test", protocol = protocol)).map { it.id },
                    protocol.name,
                )
            }
        } finally { client.close() }
    }

    @Test
    fun skipsNonObjectModelEntriesAndKeepsValidModelsForAllProtocols() = runTest {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/models", "/v1/models" -> respond("""{"data":[null,17,{"id":"valid-model"}]}""")
                "/v1beta/models" -> respond("""{"models":[null,"bad",{"name":"models/valid-model","supportedGenerationMethods":["generateContent"]}]}""")
                else -> error("Unexpected path")
            }
        })
        try {
            val discovery = OpenAiCompatibleModelDiscovery(client, FakeVault(emptyMap()))
            for (protocol in listOf(ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES, ProviderProtocol.ANTHROPIC, ProviderProtocol.GEMINI)) {
                assertEquals(
                    listOf("valid-model"),
                    discovery.discover(profile().copy(baseUrl = "https://example.test", protocol = protocol)).map { it.id },
                    protocol.name,
                )
            }
        } finally {
            client.close()
        }
    }

    private fun profile() = OpenAiCompatibleProfile("test-provider", "Test", "https://example.test/v1", "chosen-model")

    private fun geminiOAuthProfile() = profile().copy(
        id = "gemini-oauth",
        baseUrl = "https://generativelanguage.googleapis.com",
        protocol = ProviderProtocol.GEMINI,
        oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
    )

    private fun geminiOAuthCredentials(profile: OpenAiCompatibleProfile): MutableCredentialVault {
        val refreshCredentials = me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore
        return MutableCredentialVault(mapOf(
            (profile.id to "apiKey") to "api-secret",
            (profile.id to refreshCredentials.ACCESS_TOKEN) to "rejected-access",
            (profile.id to refreshCredentials.EXPIRES_AT) to "9999999999999",
            (profile.id to refreshCredentials.REFRESH_TOKEN) to "refresh-token",
        ))
    }

    private class MutableCredentialVault(initial: Map<Pair<String, String>, String>) : CredentialVault {
        val values = initial.toMutableMap()
        override fun getSecret(providerId: String, credentialName: String): String? = values[providerId to credentialName]
        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
            values[providerId to credentialName] = value
            return true
        }
        override fun removeSecret(providerId: String, credentialName: String): Boolean {
            values.remove(providerId to credentialName)
            return true
        }
    }

    private class FakeVault(private val values: Map<String, String>) : CredentialVault {
        override fun getSecret(providerId: String, credentialName: String): String? = values[credentialName]
        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean = false
        override fun removeSecret(providerId: String, credentialName: String): Boolean = false
    }
}
