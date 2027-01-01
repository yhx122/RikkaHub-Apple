package me.rerere.rikkahub.shared.core.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore

class ProviderProfileRepositoryTest {
    @Test
    fun deletingProfileRemovesAllOwnedCredentialsAndSelectsRemainingProfile() {
        val store = MutableProviderProfileStore()
        val repository = ProviderProfileRepository(store)
        val deleted = OpenAiCompatibleProfile(
            "delete-me", "Delete me", "https://api.example.test/v1", "model",
            customHeaderNames = listOf("X-Token"),
            oauth = OAuthClientConfig("https://auth.example.test/a", "https://auth.example.test/t", "client", "rikkahub://oauth/callback"),
        )
        val retained = OpenAiCompatibleProfile("keep", "Keep", "https://other.example.test/v1", "model")
        assertTrue(repository.save(ProviderProfileCatalog(listOf(deleted, retained), deleted.id)))
        val vault = MutableCredentialVault().apply {
            setSecret(deleted.id, "apiKey", "api-secret")
            setSecret(deleted.id, "oauthClientSecret", "client-secret")
            setSecret(deleted.id, "header:X-Token", "header-secret")
            setSecret(deleted.id, OAuthCredentialVaultStore.ACCESS_TOKEN, "access")
            setSecret(deleted.id, OAuthCredentialVaultStore.REFRESH_TOKEN, "refresh")
            setSecret(deleted.id, OAuthCredentialVaultStore.ID_TOKEN, "id")
            setSecret(deleted.id, OAuthCredentialVaultStore.TOKEN_TYPE, "Bearer")
            setSecret(deleted.id, OAuthCredentialVaultStore.EXPIRES_IN, "3600")
            setSecret(deleted.id, OAuthCredentialVaultStore.EXPIRES_AT, "123456")
        }

        val result = ProviderProfileDeleteCoordinator.delete(repository, vault, deleted.id)

        assertEquals(ProviderProfileDeleteResult.Deleted(ProviderProfileCatalog(listOf(retained), retained.id), 9), result)
        assertEquals(ProviderProfileCatalog(listOf(retained), retained.id), repository.load())
        assertTrue(vault.secrets.isEmpty())
    }

    @Test
    fun failedCredentialRemovalRestoresEarlierCredentialsAndLeavesCatalog() {
        val store = MutableProviderProfileStore()
        val repository = ProviderProfileRepository(store)
        val profile = OpenAiCompatibleProfile("profile", "Profile", "https://api.example.test/v1", "model", listOf("X-Token"))
        val catalog = ProviderProfileCatalog(listOf(profile), profile.id)
        assertTrue(repository.save(catalog))
        val vault = MutableCredentialVault().apply {
            setSecret(profile.id, "apiKey", "api-secret")
            setSecret(profile.id, "header:X-Token", "header-secret")
            failRemoveName = "header:X-Token"
        }

        val result = ProviderProfileDeleteCoordinator.delete(repository, vault, profile.id)

        assertEquals(ProviderProfileDeleteResult.Failed(rollbackFailed = false), result)
        assertEquals(catalog, repository.load())
        assertEquals("api-secret", vault.getSecret(profile.id, "apiKey"))
        assertEquals("header-secret", vault.getSecret(profile.id, "header:X-Token"))
    }

    @Test
    fun failedCatalogWriteRestoresCredentialsAndOriginalProfile() {
        val store = MutableProviderProfileStore()
        val repository = ProviderProfileRepository(store)
        val profile = OpenAiCompatibleProfile("profile", "Profile", "https://api.example.test/v1", "model")
        val catalog = ProviderProfileCatalog(listOf(profile), profile.id)
        assertTrue(repository.save(catalog))
        val vault = MutableCredentialVault().apply { setSecret(profile.id, "apiKey", "api-secret") }
        store.failNextWrite = true

        val result = ProviderProfileDeleteCoordinator.delete(repository, vault, profile.id)

        assertEquals(ProviderProfileDeleteResult.Failed(rollbackFailed = false), result)
        assertEquals(catalog, repository.load())
        assertEquals("api-secret", vault.getSecret(profile.id, "apiKey"))
    }

    @Test
    fun storesMultipleProfilesAndActiveSelectionWithoutCredentials() {
        var raw: String? = null
        val repository = ProviderProfileRepository(object : ProviderProfileStore {
            override fun read(): String? = raw

            override fun write(serializedCatalog: String): Boolean {
                raw = serializedCatalog
                return true
            }
        })
        val catalog = ProviderProfileCatalog(
            profiles = listOf(
                OpenAiCompatibleProfile("remote", "Remote", "https://api.example.test/v1", "example-chat"),
                OpenAiCompatibleProfile("local", "Local", "http://192.168.1.8:11434/v1", "qwen3", customHeaderNames = listOf("X-Provider-Token")),
            ),
            activeProfileId = "local",
        )

        assertTrue(repository.save(catalog))
        assertEquals(catalog, repository.load())
        assertEquals(false, raw.orEmpty().contains("apiKey"))
        assertTrue(raw.orEmpty().contains("X-Provider-Token"))
        assertEquals(false, raw.orEmpty().contains("header-value"))
    }

    @Test
    fun persistsOAuthClientEndpointsAndRedirectButNeverClientOrTokenSecrets() {
        var raw: String? = null
        val repository = ProviderProfileRepository(object : ProviderProfileStore {
            override fun read(): String? = raw
            override fun write(serializedCatalog: String): Boolean { raw = serializedCatalog; return true }
        })
        val profile = OpenAiCompatibleProfile(
            "oauth-profile", "OAuth", "https://api.example.test/v1", "model",
            oauth = OAuthClientConfig(
                authorizationEndpoint = "https://auth.example.test/authorize",
                tokenEndpoint = "https://auth.example.test/token",
                clientId = "public-client",
                redirectUri = "rikkahub://oauth/callback",
                scope = "profile chat",
                resources = listOf("https://resource.example.test"),
            ),
        )

        assertTrue(repository.save(ProviderProfileCatalog(listOf(profile), profile.id)))
        assertEquals(profile, repository.load().profiles.single())
        assertTrue(raw.orEmpty().contains("public-client"))
        assertEquals(false, raw.orEmpty().contains("oauthClientSecret"))
        assertEquals(false, raw.orEmpty().contains("oauthAccessToken"))
        assertEquals(false, raw.orEmpty().contains("oauthRefreshToken"))
    }

    @Test
    fun rejectsCredentialsInBaseUrlAndUnknownActiveProfile() {
        var writes = 0
        val repository = ProviderProfileRepository(object : ProviderProfileStore {
            override fun read(): String? = null

            override fun write(serializedCatalog: String): Boolean {
                writes++
                return true
            }
        })

        assertEquals(
            false,
            repository.save(
                ProviderProfileCatalog(
                    profiles = listOf(OpenAiCompatibleProfile("remote", "Remote", "https://user:secret@api.example.test/v1", "model")),
                    activeProfileId = "remote",
                )
            ),
        )
        assertEquals(false, repository.save(ProviderProfileCatalog(activeProfileId = "missing")))
        assertEquals(0, writes)
    }

    @Test
    fun rejectsHttpBaseUrlWithoutHost() {
        val repository = ProviderProfileRepository(object : ProviderProfileStore {
            override fun read(): String? = null

            override fun write(serializedCatalog: String): Boolean = true
        })

        assertEquals(
            false,
            repository.save(
                ProviderProfileCatalog(
                    profiles = listOf(OpenAiCompatibleProfile("missing-host", "Missing host", "https:///v1", "model")),
                )
            ),
        )
    }

    @Test
    fun rejectsInvalidOrDuplicateCustomHeaderNamesBeforePersisting() {
        var writes = 0
        val repository = ProviderProfileRepository(object : ProviderProfileStore {
            override fun read(): String? = null
            override fun write(serializedCatalog: String): Boolean { writes++; return true }
        })

        val invalidNames = listOf(
            listOf(""),
            listOf("X-Valid", "X-Bad: value"),
            listOf("X-Valid\r\nInjected"),
            listOf("X-Token", "x-token"),
        )
        invalidNames.forEach { names ->
            assertEquals(
                false,
                repository.save(
                    ProviderProfileCatalog(
                        profiles = listOf(
                            OpenAiCompatibleProfile("profile", "Profile", "https://api.example.test/v1", "model", names),
                        ),
                    ),
                ),
            )
        }
        assertEquals(0, writes)
    }
}

private class MutableProviderProfileStore : ProviderProfileStore {
    var raw: String? = null
    var failNextWrite = false
    override fun read(): String? = raw
    override fun write(serializedCatalog: String): Boolean {
        if (failNextWrite) {
            failNextWrite = false
            return false
        }
        raw = serializedCatalog
        return true
    }
}

private class MutableCredentialVault : CredentialVault {
    val secrets = mutableMapOf<Pair<String, String>, String>()
    var failRemoveName: String? = null
    override fun getSecret(providerId: String, credentialName: String): String? = secrets[providerId to credentialName]
    override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
        secrets[providerId to credentialName] = value
        return true
    }
    override fun removeSecret(providerId: String, credentialName: String): Boolean {
        if (credentialName == failRemoveName) return false
        secrets.remove(providerId to credentialName)
        return true
    }
}
