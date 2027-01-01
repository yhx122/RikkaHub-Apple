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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RikkaHubSearchProviderTest {
    @Test
    fun searchUsesOriginalEndpointAuthBodyAndMapsSourcedAnswer() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"answer":"A cited answer","sources":[{"name":"First source","url":"https://example.test/1","snippet":"First excerpt"},{"name":"Second source","url":"https://example.test/2","snippet":"Second excerpt"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = RikkaHubSearchProvider(client, SearchCredentialProvider { "rikka-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin & Compose") },
                    commonOptions = SearchCommonOptions(resultSize = 1),
                    serviceOptions = buildJsonObject { put("depth", "deep") },
                ),
            ))

            assertEquals("POST", request?.method?.value)
            assertEquals("https://api.rikka-ai.com/v1/search", request?.url.toString())
            assertEquals("Bearer rikka-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            assertEquals("Kotlin & Compose", body["q"]?.jsonPrimitive?.content)
            assertEquals("deep", body["depth"]?.jsonPrimitive?.content)
            assertEquals("sourcedAnswer", body["outputType"]?.jsonPrimitive?.content)
            assertEquals("false", body["includeImages"]?.jsonPrimitive?.content)
            assertEquals("A cited answer", result.value.answer)
            assertEquals(listOf(SearchResultItem("First source", "https://example.test/1", "First excerpt")), result.value.items)
        } finally { client.close() }
    }

    @Test
    fun defaultDepthAndUnsupportedScrapeDoNotMakeExtraRequest() = runTest {
        var requests = 0
        var depth: String? = null
        val client = HttpClient(MockEngine { request ->
            requests++
            depth = Json.parseToJsonElement((request.body as TextContent).text).jsonObject["depth"]?.jsonPrimitive?.content
            respond("""{"answer":"","sources":[]}""")
        })
        try {
            val provider = RikkaHubSearchProvider(client, SearchCredentialProvider { "key" })
            assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertEquals("standard", depth)
            assertNull(provider.scrapeParameters)
            assertEquals(
                "RikkaHub does not support scraping",
                assertIs<SearchProviderResult.Failure>(provider.scrape(
                    SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
                )).message,
            )
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun missingQueryAndKeyDoNotSendRequestAndHttpErrorDoesNotExposeBody() = runTest {
        var requests = 0
        val secretBody = "private upstream diagnostic"
        val client = HttpClient(MockEngine { request ->
            requests++
            if (request.headers[HttpHeaders.Authorization] == "Bearer key") {
                respond(secretBody, HttpStatusCode.TooManyRequests, headers = headersOf(HttpHeaders.ContentType, "text/plain"))
            } else {
                respond("unexpected")
            }
        })
        try {
            val withoutKey = RikkaHubSearchProvider(client, SearchCredentialProvider { null })
            assertEquals(
                "RikkaHub search query is required",
                assertIs<SearchProviderResult.Failure>(withoutKey.search(SearchProviderRequest(buildJsonObject { put("query", " ") }))).message,
            )
            assertEquals(
                "RikkaHub API key is required",
                assertIs<SearchProviderResult.Failure>(withoutKey.search(SearchProviderRequest(buildJsonObject { put("query", "query") }))).message,
            )
            assertEquals(0, requests)

            val failure = assertIs<SearchProviderResult.Failure>(RikkaHubSearchProvider(
                client,
                SearchCredentialProvider { "key" },
            ).search(SearchProviderRequest(buildJsonObject { put("query", "query") })))
            assertTrue(failure.retryable)
            assertEquals("RikkaHub search failed (HTTP 429)", failure.message)
            assertFalse(failure.message.contains(secretBody))
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun responseIsDecodedAsJsonRatherThanEventStream() = runTest {
        val client = HttpClient(MockEngine {
            respond("data: {\"answer\":\"text\",\"sources\":[]}\n\n", headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val result = assertIs<SearchProviderResult.Failure>(RikkaHubSearchProvider(
                client,
                SearchCredentialProvider { "key" },
            ).search(SearchProviderRequest(buildJsonObject { put("query", "query") })))
            assertEquals("RikkaHub returned an invalid response", result.message)
        } finally { client.close() }
    }
}
