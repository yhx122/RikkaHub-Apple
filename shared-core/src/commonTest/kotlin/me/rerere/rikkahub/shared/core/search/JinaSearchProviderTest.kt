package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class JinaSearchProviderTest {
    @Test
    fun searchUsesJinaBodyBearerHeadersAndMapsDataWithRequestedLimit() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"code":200,"status":200,"data":[{"title":"First","url":"https://example.test/1","description":"First description","content":"full text","usage":{"tokens":4}},{"title":"Second","url":"https://example.test/2","description":"Second description"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = JinaSearchProvider(client, SearchCredentialProvider { "jina-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin & Compose") },
                    commonOptions = SearchCommonOptions(resultSize = 1),
                    serviceOptions = buildJsonObject { put("searchUrl", "https://jina.example/search") },
                ),
            ))

            assertEquals("https://jina.example/search", request?.url.toString())
            assertEquals("Bearer jina-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals("application/json", request?.headers?.get(HttpHeaders.Accept))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            assertEquals("Kotlin & Compose", body["q"]?.jsonPrimitive?.content)
            assertEquals(1, result.value.items.size)
            assertEquals(SearchResultItem("First", "https://example.test/1", "First description"), result.value.items.single())
        } finally { client.close() }
    }

    @Test
    fun scrapeUsesReaderEndpointAndMarkdownFormatHeader() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"code":200,"status":200,"data":{"title":"Article","description":"Short summary","url":"https://example.test/article","content":"# Article\nBody","publishedTime":"2026-01-02","usage":{"tokens":13}}}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = JinaSearchProvider(client, SearchCredentialProvider { "reader-secret" })
            val result = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("url", "https://example.test/article") },
                    serviceOptions = buildJsonObject { put("scrapeUrl", "https://jina.example/read") },
                ),
            ))

            assertEquals("https://jina.example/read", request?.url.toString())
            assertEquals("Bearer reader-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals("application/json", request?.headers?.get(HttpHeaders.Accept))
            assertEquals("markdown", request?.headers?.get("X-Return-Format"))
            assertEquals("https://example.test/article", body["url"]?.jsonPrimitive?.content)
            assertEquals(
                ScrapedSearchResultUrl(
                    "https://example.test/article",
                    "# Article\nBody",
                    ScrapedSearchMetadata("Article", "Short summary"),
                ),
                result.value.urls.single(),
            )
        } finally { client.close() }
    }

    @Test
    fun rejectsInvalidInputAndMissingCredentialsWithoutRequest() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("unexpected")
        })
        try {
            val provider = JinaSearchProvider(client, SearchCredentialProvider { " " })
            val missingQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", " ") }),
            ))
            assertEquals("Jina search query is required", missingQuery.message)
            val invalidUrl = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "file:///private/data") }),
            ))
            assertEquals("Jina scrape URL must use HTTP or HTTPS", invalidUrl.message)
            val missingKey = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertEquals("Jina API key is required", missingKey.message)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun providerFailureIsSafeAndRetryableOnlyForRateLimitsAndServerErrors() = runTest {
        var status = HttpStatusCode.TooManyRequests
        val secretBody = "private provider error details"
        val client = HttpClient(MockEngine {
            respond(secretBody, status, headers = headersOf(HttpHeaders.ContentType, "text/plain"))
        })
        try {
            val provider = JinaSearchProvider(client, SearchCredentialProvider { "key" })
            val rateLimited = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertTrue(rateLimited.retryable)
            assertEquals("Jina request failed (HTTP 429)", rateLimited.message)
            assertFalse(rateLimited.message.contains(secretBody))

            status = HttpStatusCode.BadRequest
            val rejected = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertFalse(rejected.retryable)
        } finally { client.close() }
    }
}
