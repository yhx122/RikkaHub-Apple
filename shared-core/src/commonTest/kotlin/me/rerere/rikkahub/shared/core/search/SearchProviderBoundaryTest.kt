package me.rerere.rikkahub.shared.core.search

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SearchProviderBoundaryTest {
    @Test
    fun searchAndScrapeResultsKeepProtocolMetadataDistinct() {
        val search = SearchResult(
            answer = "summary",
            items = listOf(SearchResultItem(
                title = "A result",
                url = "https://example.test/page",
                text = "snippet",
                publishedDate = "2025-01-02",
                highlights = listOf("highlight"),
            )),
            images = listOf("https://example.test/image.png"),
            retrievedAt = "2026-12-27T12:00:00Z",
        )
        val scraped = ScrapedSearchResult(
            urls = listOf(ScrapedSearchResultUrl(
                url = "https://example.test/page",
                content = "full page",
                metadata = ScrapedSearchMetadata("A result", "Description", "en", "2025-01-02"),
            )),
            retrievedAt = "2026-12-27T12:01:00Z",
        )

        assertEquals(search, Json.decodeFromString<SearchResult>(Json.encodeToString(search)))
        assertEquals(scraped, Json.decodeFromString<ScrapedSearchResult>(Json.encodeToString(scraped)))
    }

    @Test
    fun providerBoundaryCarriesOpaqueOptionsAndTypedSearchAndScrapeOutcomes() = runTest {
        val request = SearchProviderRequest(
            parameters = buildJsonObject { put("query", "kotlin multiplatform") },
            commonOptions = SearchCommonOptions(resultSize = 7),
            serviceOptions = buildJsonObject { put("domainFilter", "example.test") },
        )
        val provider = FakeSearchProvider()

        val search = assertIs<SearchProviderResult.Success<*>>(provider.search(request))
        val scrape = assertIs<SearchProviderResult.Failure>(provider.scrape(request))

        assertEquals(request, provider.lastRequest)
        assertEquals("Fake", provider.name)
        val searchValue = assertIs<SearchResult>(search.value)
        assertEquals("https://example.test/", searchValue.items.single().url)
        assertEquals("Provider scrape failed", scrape.message)
        assertEquals(true, scrape.retryable)
    }

    private class FakeSearchProvider : SearchProviderBoundary {
        override val name = "Fake"
        override val searchParameters = buildJsonObject { put("query", "string") }
        override val scrapeParameters = buildJsonObject { put("urls", "array") }
        var lastRequest: SearchProviderRequest? = null

        override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
            lastRequest = request
            return SearchProviderResult.Success(SearchResult(
                items = listOf(SearchResultItem("Result", "https://example.test/", "snippet")),
            ))
        }

        override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
            lastRequest = request
            return SearchProviderResult.Failure("Provider scrape failed", retryable = true)
        }
    }
}
