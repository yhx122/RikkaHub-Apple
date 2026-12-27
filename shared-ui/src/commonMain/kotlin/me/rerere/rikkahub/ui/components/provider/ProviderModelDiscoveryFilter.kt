package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel

/** Filters a discovered model by the display name or identifier while retaining provider order. */
internal fun filterDiscoveredModels(models: List<DiscoveredModel>, query: String): List<DiscoveredModel> {
    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return models
    return models.filter { model ->
        model.id.contains(normalizedQuery, ignoreCase = true) ||
            model.displayName.contains(normalizedQuery, ignoreCase = true)
    }
}
