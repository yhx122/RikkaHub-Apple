package me.rerere.rikkahub.ui.components.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ProviderHeaderDraftsTest {
    @Test
    fun blankExistingValuesPreserveHeaderNamesAndVaultSecrets() {
        val result = assertIs<ProviderHeaderValidation.Valid>(
            validateProviderHeaderDrafts(
                listOf(
                    ProviderHeaderDraft("X-Org-Key", originalName = "X-Org-Key", hasStoredValue = true),
                    ProviderHeaderDraft(),
                ),
            ),
        ).headers

        assertEquals(listOf("X-Org-Key"), result.names)
        assertEquals(emptyMap(), result.secretValues)
    }

    @Test
    fun newAndUpdatedValuesAreReturnedForVaultOnlyPersistence() {
        val result = assertIs<ProviderHeaderValidation.Valid>(
            validateProviderHeaderDrafts(
                listOf(
                    ProviderHeaderDraft("X-Org-Key", "replace-me", "X-Org-Key", hasStoredValue = true),
                    ProviderHeaderDraft("X-Route", "route-secret"),
                ),
            ),
        ).headers

        assertEquals(listOf("X-Org-Key", "X-Route"), result.names)
        assertEquals(mapOf("X-Org-Key" to "replace-me", "X-Route" to "route-secret"), result.secretValues)
    }

    @Test
    fun rejectsDuplicateInvalidAndValueLessNewHeaders() {
        assertIs<ProviderHeaderValidation.Invalid>(
            validateProviderHeaderDrafts(listOf(ProviderHeaderDraft("X-Trace", "a"), ProviderHeaderDraft("x-trace", "b"))),
        )
        assertIs<ProviderHeaderValidation.Invalid>(validateProviderHeaderDrafts(listOf(ProviderHeaderDraft("Bad Name", "x"))))
        assertIs<ProviderHeaderValidation.Invalid>(validateProviderHeaderDrafts(listOf(ProviderHeaderDraft("X-New"))))
    }
}
