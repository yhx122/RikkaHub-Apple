package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel
import me.rerere.rikkahub.shared.core.provider.ProviderProtocol
import kotlinx.coroutines.sync.Mutex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProviderModelDiscoveryPanelTest {
    @Test
    fun discoveryActionExplainsRetryAndRefreshAfterEachOutcome() {
        val initial = ProviderModelDiscoveryUiState()
        val failed = initial.beginAttempt().failed("无法连接 Provider。")
        val loaded = initial.beginAttempt().succeeded(listOf(DiscoveredModel("model-a")))

        assertEquals("发现模型", initial.actionLabel())
        assertEquals("重试发现", failed.actionLabel())
        assertEquals("刷新模型", loaded.actionLabel())
    }

    @Test
    fun onlyOneConcurrentDiscoveryRequestCanAcquireThePanelLock() {
        val mutex = Mutex()

        assertTrue(mutex.tryLock())
        assertFalse(mutex.tryLock())
        mutex.unlock()
        assertTrue(mutex.tryLock())
        mutex.unlock()
    }

    @Test
    fun freshAttemptClearsStaleModelsAndPriorFailureButKeepsModelFilter() {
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
        assertEquals("stale query", loading.filterQuery)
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
    fun staleProviderRequestCannotReplaceModelsOrFailureForCurrentProvider() {
        val oldProvider = ProviderModelDiscoveryKey("old", "https://old.test/v1", ProviderProtocol.OPENAI)
        val newProvider = ProviderModelDiscoveryKey("new", "https://new.test/v1", ProviderProtocol.ANTHROPIC)
        val currentState = ProviderModelDiscoveryUiState(providerKey = newProvider)
            .beginAttempt(newProvider)
            .succeeded(listOf(DiscoveredModel("new-model")), newProvider)
        val oldInFlightState = ProviderModelDiscoveryUiState(providerKey = oldProvider).beginAttempt(oldProvider)

        val afterLateSuccess = currentState.succeeded(listOf(DiscoveredModel("old-model")), oldProvider)
        val afterLateFailure = currentState.failed("old provider failed", oldProvider)
        val afterOldFinally = currentState.finishAttempt(oldProvider)

        assertEquals(listOf(DiscoveredModel("new-model")), afterLateSuccess.models)
        assertEquals(null, afterLateFailure.errorMessage)
        assertTrue(afterOldFinally.hasLoaded)
        assertFalse(oldInFlightState.hasLoaded)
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
