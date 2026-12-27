package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel

/** Matches Android's stable model-ID ordering, then filters by display name or identifier. */
internal fun filterDiscoveredModels(models: List<DiscoveredModel>, query: String): List<DiscoveredModel> {
    val ordered = models.sortedBy { it.id.lowercase() }
    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return ordered
    return ordered.filter { model ->
        model.id.contains(normalizedQuery, ignoreCase = true) ||
            model.displayName.contains(normalizedQuery, ignoreCase = true)
    }
}
