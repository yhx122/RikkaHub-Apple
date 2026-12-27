package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderModelDiscoveryPanelTest {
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
