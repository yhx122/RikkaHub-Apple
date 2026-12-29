package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TavilySearchProviderTest {
    @Test
    fun searchSendsAndroidOptionsAndMapsAnswerImagesAndResults() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"answer":"summary","images":["https://img.example/a"],"results":[{"title":"A","url":"https://example.test/a","content":"excerpt","score":0.9}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = TavilySearchProvider(client, SearchCredentialProvider { "secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin"); put("topic", "news") },
                    commonOptions = SearchCommonOptions(8),
                    serviceOptions = buildJsonObject { put("depth", "basic"); put("includeAnswer", true) },
                ),
            ))
            assertEquals("POST", request?.method?.value)
            assertEquals("https://api.tavily.com/search", request?.url?.let { "${it.protocol.name}://${it.host}${it.encodedPath}" })
            assertEquals("Bearer secret", request?.headers?.get(HttpHeaders.Authorization))
            val body = Json.parseToJsonElement((request!!.body as TextContent).text) as kotlinx.serialization.json.JsonObject
            assertEquals("Kotlin", body["query"]?.jsonPrimitive?.content)
            assertEquals("news", body["topic"]?.jsonPrimitive?.content)
            assertEquals("basic", body["search_depth"]?.jsonPrimitive?.content)
            assertEquals("8", body["max_results"]?.jsonPrimitive?.content)
            assertEquals("advanced", body["include_answer"]?.jsonPrimitive?.content)
            assertEquals("summary", result.value.answer)
            assertEquals("https://img.example/a", result.value.images.single())
            assertEquals("excerpt", result.value.items.single().text)
        } finally { client.close() }
    }

    @Test
    fun invalidQueryAndTopicDoNotCallServiceAndScrapeIsNotAdvertised() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = TavilySearchProvider(client, SearchCredentialProvider { "secret" })
            assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", " ") }),
            ))
            assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "news"); put("topic", "unsupported") }),
            ))
            assertEquals(0, requests)
            assertEquals(null, provider.scrapeParameters)
            assertEquals(
                "Tavily scraping is not available in the shared provider",
                assertIs<SearchProviderResult.Failure>(provider.scrape(
                    SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
                )).message,
            )
        } finally { client.close() }
    }

    @Test
    fun retryableHttpErrorsAreClassifiedWithoutReturningServiceBody() = runTest {
        val privateBody = "sensitive service response"
        val client = HttpClient(MockEngine {
            respond(privateBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = TavilySearchProvider(client, SearchCredentialProvider { "secret" })
            val failure = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "Kotlin") }),
            ))
            assertTrue(failure.retryable)
            assertEquals("Tavily search failed (HTTP 429)", failure.message)
            assertFalse(failure.message.contains(privateBody))
        } finally { client.close() }
    }
}
