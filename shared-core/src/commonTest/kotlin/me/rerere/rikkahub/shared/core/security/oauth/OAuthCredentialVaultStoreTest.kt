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
        val store = OAuthCredentialVaultStore(vault)
        assertTrue(store.save("provider", OAuthTokenResponse("access", refreshToken = "refresh", idToken = "id")))
        assertEquals("access", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals("refresh", vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals("id", vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))

        assertTrue(store.save("provider", OAuthTokenResponse("next")))
        assertEquals("next", vault.getSecret("provider", OAuthCredentialVaultStore.ACCESS_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.REFRESH_TOKEN))
        assertEquals(null, vault.getSecret("provider", OAuthCredentialVaultStore.ID_TOKEN))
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
