package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderCredentialDraftVaultTest {
    @Test
    fun draftApiKeyIsVisibleOnlyForItsProviderAndDoesNotChangeStoredSecrets() {
        val stored = mutableMapOf(
            ("provider-a" to "apiKey") to "stored-key",
            ("provider-a" to "header:X-Tenant") to "tenant-secret",
            ("provider-b" to "apiKey") to "other-provider-key",
        )
        val delegate = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = stored[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
                stored[providerId to credentialName] = value
                return true
            }
            override fun removeSecret(providerId: String, credentialName: String): Boolean {
                stored.remove(providerId to credentialName)
                return true
            }
        }

        val draft = ProviderCredentialDraftVault(delegate, "provider-a", "new-unsaved-key")

        assertEquals("new-unsaved-key", draft.getSecret("provider-a", "apiKey"))
        assertEquals("tenant-secret", draft.getSecret("provider-a", "header:X-Tenant"))
        assertEquals("other-provider-key", draft.getSecret("provider-b", "apiKey"))
        assertEquals("stored-key", stored["provider-a" to "apiKey"])
    }

    @Test
    fun blankDraftKeepsExistingStoredApiKeyAvailable() {
        val delegate = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = "stored-key"
            override fun setSecret(providerId: String, credentialName: String, value: String) = true
            override fun removeSecret(providerId: String, credentialName: String) = true
        }

        assertEquals("stored-key", ProviderCredentialDraftVault(delegate, "provider-a", " ").getSecret("provider-a", "apiKey"))
    }

    @Test
    fun modelDiscoveryUsesUnsavedDraftApiKeyWithoutPersistingIt() = runTest {
        val stored = mutableMapOf(("provider-a" to "apiKey") to "stored-key")
        val delegate = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = stored[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
                stored[providerId to credentialName] = value
                return true
            }
            override fun removeSecret(providerId: String, credentialName: String): Boolean {
                stored.remove(providerId to credentialName)
                return true
            }
        }
        var authorization: String? = null
        val client = HttpClient(MockEngine { request ->
            authorization = request.headers[HttpHeaders.Authorization]
            respond("""{"data":[{"id":"draft-visible-model"}]}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val profile = OpenAiCompatibleProfile("provider-a", "Provider", "https://example.test/v1", "old-model")
            val discovery = OpenAiCompatibleModelDiscovery(client, ProviderCredentialDraftVault(delegate, profile.id, "new-unsaved-key"))

            assertEquals("draft-visible-model", discovery.discover(profile).single().id)
            assertEquals("Bearer new-unsaved-key", authorization)
            assertEquals("stored-key", stored[profile.id to "apiKey"])
        } finally {
            client.close()
        }
    }
}
