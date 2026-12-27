package me.rerere.rikkahub.shared.core.security.oauth

import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OAuthCredentialVaultStoreTest {
    @Test
    fun storesTokensInVaultAndRemovesStaleOptionalValues() = runTest {
        val vault = FakeVault()
        val store = OAuthCredentialVaultStore(vault) { 1_000L }
        assertTrue(store.save("provider", OAuthTokenResponse("access", refreshToken = "refresh", idToken = "id", expiresIn = 60)))
        assertEquals("access", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals("refresh", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals("id", vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))
        assertEquals("60", vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_IN))
        assertEquals("61000", vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))

        assertTrue(store.save("provider", OAuthTokenResponse("next")))
        assertEquals("next", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))
    }

    @Test
    fun refreshRotationReplacesRefreshTokenAndMissingRefreshTokenPreservesPriorValue() = runTest {
        val vault = FakeVault()
        val store = OAuthCredentialVaultStore(vault) { 10_000L }
        assertTrue(store.save("provider", OAuthTokenResponse("access-1", refreshToken = "refresh-1", idToken = "id-1", expiresIn = 60)))

        assertTrue(store.saveRefreshResponse("provider", OAuthTokenResponse("access-2", refreshToken = "refresh-2", expiresIn = 120)))
        assertEquals("refresh-2", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals("id-1", vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))
        assertEquals("130000", vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))

        assertTrue(store.saveRefreshResponse("provider", OAuthTokenResponse("access-3")))
        assertEquals("refresh-2", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals("id-1", vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))
        // The latest response omitted expires_in, so the previous token expiry is no longer valid.
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_IN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))
    }

    @Test
    fun refreshWriteFailureKeepsPreviousCredentialsAndExpiry() = runTest {
        val vault = FakeVault().apply {
            setSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN, "old-access")
            setSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN, "old-refresh")
            setSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT, "99999")
            failSetFor = OAuthCredentialVaultStore.REFRESH_TOKEN
        }
        val store = OAuthCredentialVaultStore(vault) { 1_000L }

        assertFalse(store.saveRefreshResponse("provider", OAuthTokenResponse("new-access", refreshToken = "rotated")))
        assertEquals("old-access", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals("old-refresh", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals("99999", vault.getSecret("provider", OAuthCredentialVaultStore.EXPIRES_AT))
    }

    @Test
    fun expiryCalculationRejectsUnknownNonPositiveAndOverflowValues() {
        assertEquals(61_000L, OAuthTokenResponse("a", expiresIn = 60).expiresAtEpochMillis(1_000L))
        assertEquals(null, OAuthTokenResponse("a").expiresAtEpochMillis(1_000L))
        assertEquals(null, OAuthTokenResponse("a", expiresIn = 0).expiresAtEpochMillis(1_000L))
        assertEquals(null, OAuthTokenResponse("a", expiresIn = Long.MAX_VALUE).expiresAtEpochMillis(Long.MAX_VALUE - 1))
    }

    @Test
    fun restoresPriorValuesWhenAnyWriteFails() = runTest {
        val vault = FakeVault().apply {
            setSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN, "old-access")
            setSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN, "old-refresh")
            failSetFor = OAuthCredentialVaultStore.REFRESH_TOKEN
        }

        assertFalse(OAuthCredentialVaultStore(vault).save("provider", OAuthTokenResponse("new-access", refreshToken = "new-refresh")))
        assertEquals("old-access", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals("old-refresh", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
    }

    @Test
    fun clearsOldAccountTokensAndRestoresThemIfRemovalFails() {
        val vault = FakeVault().apply {
            setSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN, "old-access")
            setSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN, "old-refresh")
            setSecret("provider", OAuthCredentialVaultStore.ID_TOKEN, "old-id")
            failRemoveFor = OAuthCredentialVaultStore.REFRESH_TOKEN
        }
        val store = OAuthCredentialVaultStore(vault)

        assertFalse(store.clear("provider"))
        assertEquals("old-access", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals("old-refresh", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals("old-id", vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))

        vault.failRemoveFor = null
        assertTrue(store.clear("provider"))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))
    }

    private class FakeVault : CredentialVault {
        private val values = mutableMapOf<Pair<String, String>, String>()
        var failSetFor: String? = null
        var failRemoveFor: String? = null

        override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
            if (credentialName == failSetFor) return false
            values[providerId to credentialName] = value
            return true
        }
        override fun removeSecret(providerId: String, credentialName: String): Boolean {
            if (credentialName == failRemoveFor) return false
            values.remove(providerId to credentialName)
            return true
        }
    }
}
