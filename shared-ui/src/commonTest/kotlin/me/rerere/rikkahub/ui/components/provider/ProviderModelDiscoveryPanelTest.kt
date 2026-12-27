package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderModelDiscoveryPanelTest {
    @Test
    fun filtersByDisplayNameOrModelIdWithoutChangingSourceOrder() {
        val models = listOf(
            DiscoveredModel("vendor/alpha-chat", "Alpha Chat"),
            DiscoveredModel("beta-chat"),
            DiscoveredModel("vendor/gamma", "Gamma Reasoning"),
        )

        assertEquals(listOf(models[0], models[2]), filterDiscoveredModels(models, " VENDOR/ "))
        assertEquals(listOf(models[1]), filterDiscoveredModels(models, "BETA"))
        assertEquals(models, filterDiscoveredModels(models, "  "))
        assertEquals(emptyList(), filterDiscoveredModels(models, "missing"))
    }
}
