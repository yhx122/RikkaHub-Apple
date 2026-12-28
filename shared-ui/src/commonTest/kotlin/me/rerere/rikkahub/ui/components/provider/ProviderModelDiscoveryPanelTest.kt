package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderModelDiscoveryPanelTest {
    @Test
    fun freshAttemptClearsStaleModelsFilterAndPriorFailureBeforeLoading() {
        val original = ProviderModelDiscoveryUiState(
            models = listOf(DiscoveredModel("old-model")),
            isLoading = false,
            hasLoaded = true,
            errorMessage = "previous error",
            filterQuery = "stale query",
        )

        val loading = original.beginAttempt()

        assertEquals(emptyList(), loading.models)
        assertEquals(true, loading.isLoading)
        assertEquals(false, loading.hasLoaded)
        assertEquals(null, loading.errorMessage)
        assertEquals("", loading.filterQuery)
    }

    @Test
    fun failureKeepsAnnounceableMessageAndDoesNotRestoreOldModels() {
        val failed = ProviderModelDiscoveryUiState(
            models = listOf(DiscoveredModel("old-model")),
            isLoading = true,
            hasLoaded = false,
            filterQuery = "old",
        ).failed("无法连接 Provider。")

        assertEquals(emptyList(), failed.models)
        assertEquals(false, failed.isLoading)
        assertEquals(false, failed.hasLoaded)
        assertEquals("无法连接 Provider。", failed.errorMessage)
        assertEquals("old", failed.filterQuery)
    }

    @Test
    fun filtersByDisplayNameOrModelIdAndUsesStableModelIdOrder() {
        val models = listOf(
            DiscoveredModel("beta-chat"),
            DiscoveredModel("vendor/gamma", "Gamma Reasoning"),
            DiscoveredModel("vendor/alpha-chat", "Alpha Chat"),
        )

        assertEquals(listOf(models[2], models[1]), filterDiscoveredModels(models, " VENDOR/ "))
        assertEquals(listOf(models[0]), filterDiscoveredModels(models, "BETA"))
        assertEquals(listOf(models[0], models[2], models[1]), filterDiscoveredModels(models, "  "))
        assertEquals(emptyList(), filterDiscoveredModels(models, "missing"))
    }
}
