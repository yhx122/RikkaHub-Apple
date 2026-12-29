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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BraveSearchProviderTest {
    @Test
    fun searchUsesSubscriptionTokenAndMapsWebResults() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"type":"search","web":{"results":[{"title":"A title","url":"https://example.test/a","description":"A useful excerpt"}]}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = BraveSearchProvider(client, SearchCredentialProvider { "brave-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin & Compose") },
                    commonOptions = SearchCommonOptions(resultSize = 7),
                ),
            ))
            assertEquals("https://api.search.brave.com/res/v1/web/search", request?.url?.let { "${it.protocol.name}://${it.host}${it.encodedPath}" })
            assertEquals("Kotlin & Compose", request?.url?.parameters?.get("q"))
            assertEquals("7", request?.url?.parameters?.get("count"))
            assertEquals("brave-secret", request?.headers?.get("X-Subscription-Token"))
            assertEquals("A title", result.value.items.single().title)
            assertEquals("https://example.test/a", result.value.items.single().url)
            assertEquals("A useful excerpt", result.value.items.single().text)
        } finally { client.close() }
    }

    @Test
    fun missingQueryDoesNotCallServiceAndErrorBodyIsNotReturned() = runTest {
        var requests = 0
        val responseSecret = "sensitive response body"
        val client = HttpClient(MockEngine {
            requests++
            respond(responseSecret, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = BraveSearchProvider(client, SearchCredentialProvider { "key" })
            val invalid = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            assertFalse(invalid.retryable)
            assertEquals(0, requests)
            val limited = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "search") }),
            ))
            assertTrue(limited.retryable)
            assertFalse(limited.message.contains(responseSecret))
            assertEquals("Brave search failed (HTTP 429)", limited.message)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun scrapeIsExplicitlyUnsupported() = runTest {
        val client = HttpClient(MockEngine { error("Brave scrape must not send a request") })
        try {
            val provider = BraveSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Brave does not support scraping", result.message)
        } finally { client.close() }
    }
}
