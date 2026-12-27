package me.rerere.rikkahub.shared.core.search

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Shared options passed to Android's SearchService implementations. */
@Serializable
data class SearchCommonOptions(val resultSize: Int = 10)

/** Opaque JSON payloads preserve provider-specific query fields and settings across adapters. */
data class SearchProviderRequest(
    val parameters: JsonObject,
    val commonOptions: SearchCommonOptions = SearchCommonOptions(),
    val serviceOptions: JsonObject = JsonObject(emptyMap()),
)

/** Canonical search payload returned by the upstream search providers. */
@Serializable
data class SearchResult(
    val answer: String? = null,
    val items: List<SearchResultItem>,
    val images: List<String> = emptyList(),
    /** Retrieval time, distinct from each result's publication date. */
    val retrievedAt: String? = null,
)

@Serializable
data class SearchResultItem(
    val title: String,
    val url: String,
    val text: String,
    val publishedDate: String? = null,
    val highlights: List<String> = emptyList(),
)

@Serializable
data class ScrapedSearchResult(
    val urls: List<ScrapedSearchResultUrl>,
    /** Retrieval time, distinct from source publication metadata. */
    val retrievedAt: String? = null,
)

@Serializable
data class ScrapedSearchResultUrl(
    val url: String,
    val content: String,
    val metadata: ScrapedSearchMetadata? = null,
)

@Serializable
data class ScrapedSearchMetadata(
    val title: String? = null,
    val description: String? = null,
    val language: String? = null,
    val publishedDate: String? = null,
)

sealed interface SearchProviderResult<out T> {
    data class Success<T>(val value: T) : SearchProviderResult<T>
    data class Failure(val message: String, val retryable: Boolean = false) : SearchProviderResult<Nothing>
}

/** Cross-platform seam matching Android search and scrape operations without binding to OkHttp/UI. */
interface SearchProviderBoundary {
    val name: String
    val searchParameters: JsonObject?
    val scrapeParameters: JsonObject?

    suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult>
    suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult>
}
