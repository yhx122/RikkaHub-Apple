package me.rerere.rikkahub.shared.core.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.security.CredentialVault

class AssistantHeaderCredentialStoreTest {
    @Test
    fun storesReadsAndRemovesHeadersWithoutPersistingValuesInAssistantSnapshots() {
        val vault = MemoryVault()
        val store = AssistantHeaderCredentialStore(vault)
        val headers = listOf(AssistantCustomHeader("X-Tenant", "tenant-secret"))

        assertTrue(store.replace("assistant-1", emptyList(), headers))
        assertEquals(listOf("X-Tenant" to "tenant-secret"), store.resolve("assistant-1", listOf("X-Tenant")))
        assertEquals("tenant-secret", vault.getSecret("assistant-1", "assistant-header:x-tenant"))
        assertTrue(store.replace("assistant-1", headers, listOf(AssistantCustomHeader("Authorization", "Bearer next"))))
        assertEquals(null, store.get("assistant-1", "X-Tenant"))
        assertEquals("Bearer next", store.get("assistant-1", "authorization"))
        assertTrue(store.removeAll("assistant-1", listOf("Authorization")))
        assertEquals(null, store.get("assistant-1", "Authorization"))
    }

    @Test
    fun restoresExistingVaultValuesWhenReplacementFails() {
        val vault = MemoryVault().apply {
            setSecret("assistant-1", "assistant-header:x-tenant", "old-secret")
            failNextWrite = true
        }
        val store = AssistantHeaderCredentialStore(vault)

        assertFalse(store.replace(
            "assistant-1",
            listOf(AssistantCustomHeader("X-Tenant", "old-secret")),
            listOf(AssistantCustomHeader("X-Tenant", "new-secret")),
        ))
        assertEquals("old-secret", store.get("assistant-1", "x-tenant"))
    }

    private class MemoryVault : CredentialVault {
        private val values = mutableMapOf<Pair<String, String>, String>()
        var failNextWrite = false

        override fun getSecret(providerId: String, credentialName: String): String? = values[providerId to credentialName]

        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
            if (failNextWrite) {
                failNextWrite = false
                return false
            }
            values[providerId to credentialName] = value
            return true
        }

        override fun removeSecret(providerId: String, credentialName: String): Boolean {
            values.remove(providerId to credentialName)
            return true
        }
    }
}
