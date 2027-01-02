package me.rerere.rikkahub.ui.components.provider

import me.rerere.rikkahub.shared.core.provider.DiscoveredModel
import me.rerere.rikkahub.shared.core.provider.ProviderProtocol

/** Distinguishes results from requests started against a previous provider configuration. */
internal data class ProviderModelDiscoveryKey(
    val id: String,
    val baseUrl: String,
    val protocol: ProviderProtocol,
)

/** Visible discovery state, including errors announced by the model panel. */
internal data class ProviderModelDiscoveryUiState(
    val providerKey: ProviderModelDiscoveryKey? = null,
    val activeRequestKey: ProviderModelDiscoveryKey? = null,
    val models: List<DiscoveredModel> = emptyList(),
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
    val filterQuery: String = "",
)

/** Refreshing results clears stale choices and errors while preserving the user's model filter. */
internal fun ProviderModelDiscoveryUiState.beginAttempt(
    requestKey: ProviderModelDiscoveryKey? = providerKey,
): ProviderModelDiscoveryUiState = copy(
    activeRequestKey = requestKey,
    models = emptyList(),
    isLoading = true,
    hasLoaded = false,
    errorMessage = null,
)

internal fun ProviderModelDiscoveryUiState.succeeded(
    models: List<DiscoveredModel>,
    requestKey: ProviderModelDiscoveryKey? = activeRequestKey,
): ProviderModelDiscoveryUiState = if (requestKey != providerKey || requestKey != activeRequestKey) this else copy(
    activeRequestKey = null,
    models = models,
    isLoading = false,
    hasLoaded = true,
    errorMessage = null,
)

/** Error state keeps the message for assistive announcement and never exposes stale results. */
internal fun ProviderModelDiscoveryUiState.failed(
    message: String,
    requestKey: ProviderModelDiscoveryKey? = activeRequestKey,
): ProviderModelDiscoveryUiState = if (requestKey != providerKey || requestKey != activeRequestKey) this else copy(
    activeRequestKey = null,
    models = emptyList(),
    isLoading = false,
    hasLoaded = false,
    errorMessage = message,
)

/** A cancelled or superseded request may finish after the visible provider has changed. */
internal fun ProviderModelDiscoveryUiState.finishAttempt(
    requestKey: ProviderModelDiscoveryKey,
): ProviderModelDiscoveryUiState = if (
    providerKey != requestKey || activeRequestKey != requestKey
) this else copy(isLoading = false, activeRequestKey = null)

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
