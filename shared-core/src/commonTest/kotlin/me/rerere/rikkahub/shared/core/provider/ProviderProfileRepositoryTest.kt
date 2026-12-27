package me.rerere.rikkahub.shared.core.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProviderProfileRepositoryTest {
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
