package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel

/** Visible discovery state, including errors announced by the model panel. */
internal data class ProviderModelDiscoveryUiState(
    val models: List<DiscoveredModel> = emptyList(),
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
    val filterQuery: String = "",
)

/** Starting a fresh request discards stale model choices and any old filter/error. */
internal fun ProviderModelDiscoveryUiState.beginAttempt(): ProviderModelDiscoveryUiState = copy(
    models = emptyList(),
    isLoading = true,
    hasLoaded = false,
    errorMessage = null,
    filterQuery = "",
)

internal fun ProviderModelDiscoveryUiState.succeeded(
    models: List<DiscoveredModel>,
): ProviderModelDiscoveryUiState = copy(
    models = models,
    isLoading = false,
    hasLoaded = true,
    errorMessage = null,
)

/** Error state keeps the message for assistive announcement and never exposes stale results. */
internal fun ProviderModelDiscoveryUiState.failed(message: String): ProviderModelDiscoveryUiState = copy(
    models = emptyList(),
    isLoading = false,
    hasLoaded = false,
    errorMessage = message,
)

internal fun ProviderModelDiscoveryUiState.actionLabel(): String = when {
    errorMessage != null -> "重试发现"
    hasLoaded -> "刷新模型"
    else -> "发现模型"
}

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
