package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BingSearchProviderTest {
    @Test
    fun searchUsesOriginalBingHtmlPathAndMapsOrganicResults() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """<html><li class="b_algo"><h2><a href="https://example.test/a?x=1&amp;y=2">First &amp; More</a></h2><div class="b_caption"><p>Snippet &amp; context</p></div></li><li class="b_algo"><h2><a href="https://example.test/b">Second</a></h2><div class="b_caption"><p>Second snippet</p></div></li></html>""",
                headers = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"),
            )
        })
        try {
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(BingSearchProvider(client).search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "Kotlin & Compose") }),
            ))

            assertEquals("https://www.bing.com/search", "${request?.url?.protocol?.name}://${request?.url?.host}${request?.url?.encodedPath}")
            assertEquals("Kotlin & Compose", request?.url?.parameters?.get("q"))
            assertEquals("https://www.bing.com/search", request?.headers?.get(HttpHeaders.Referrer))
            assertTrue(request?.headers?.get(HttpHeaders.UserAgent)?.contains("Mozilla/5.0") == true)
            assertEquals(
                listOf(
                    SearchResultItem("First & More", "https://example.test/a?x=1&y=2", "Snippet & context"),
                    SearchResultItem("Second", "https://example.test/b", "Second snippet"),
                ),
                result.value.items,
            )
        } finally { client.close() }
    }

    @Test
    fun missingQueryAndNoOrganicResultsReturnFailures() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("<html>No result list</html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
        })
        try {
            val provider = BingSearchProvider(client)
            val missing = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            assertEquals("Bing search query is required", missing.message)
            assertEquals(0, requests)
            val noResults = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "not found") }),
            ))
            assertEquals("Bing returned no search results", noResults.message)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun httpFailureIsRetryableWhenBingRateLimitsWithoutLeakingBody() = runTest {
        val responseBody = "private page content"
        val client = HttpClient(MockEngine {
            respond(responseBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val result = assertIs<SearchProviderResult.Failure>(BingSearchProvider(client).search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            assertTrue(result.retryable)
            assertEquals("Bing search failed (HTTP 429)", result.message)
            assertFalse(result.message.contains(responseBody))
        } finally { client.close() }
    }

    @Test
    fun scrapeIsNotAdvertisedOrRequested() = runTest {
        val client = HttpClient(MockEngine { error("Bing scrape must not send a request") })
        try {
            val provider = BingSearchProvider(client)
            assertEquals(null, provider.scrapeParameters)
            val result = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Bing does not support scraping", result.message)
        } finally { client.close() }
    }
}
