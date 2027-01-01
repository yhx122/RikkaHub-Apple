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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TinyfishSearchProviderTest {
    @Test
    fun searchUsesEncodedQueryAndPurposeWithTinyfishKeyAndJsonMapping() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"query":"Kotlin & Compose","total_results":1,"page":1,"results":[{"position":1,"site_name":"Example","title":"Kotlin","snippet":"Current information","url":"https://example.test/kotlin"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(TinyfishSearchProvider(
                client,
                SearchCredentialProvider { "tinyfish-secret" },
            ).search(
                SearchProviderRequest(
                    buildJsonObject {
                        put("query", "Kotlin & Compose")
                        put("purpose", "Find a concise guide")
                    },
                    commonOptions = SearchCommonOptions(resultSize = 1),
                ),
            ))

            assertEquals("GET", request?.method?.value)
            assertEquals("api.search.tinyfish.ai", request?.url?.host)
            assertTrue(request?.url?.encodedQuery?.contains("%26") == true)
            assertEquals("Kotlin & Compose", request?.url?.parameters?.get("query"))
            assertEquals("Find a concise guide", request?.url?.parameters?.get("purpose"))
            assertEquals("tinyfish-secret", request?.headers?.get("X-API-Key"))
            assertEquals(listOf(SearchResultItem("Kotlin", "https://example.test/kotlin", "Current information")), result.value.items)
            assertEquals(null, result.value.answer)
        } finally { client.close() }
    }

    @Test
    fun scrapePostsOriginalUrlsMarkdownPayloadAndMapsFetchMetadata() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"results":[{"url":"https://example.test/article","final_url":"https://example.test/article/","title":"Article","description":"A page","language":"en","text":"# Article\nBody"}],"errors":[]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val result = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(TinyfishSearchProvider(
                client,
                SearchCredentialProvider { "fetch-secret" },
            ).scrape(SearchProviderRequest(buildJsonObject { put("url", "https://example.test/article") })))

            assertEquals("POST", request?.method?.value)
            assertEquals("https://api.fetch.tinyfish.ai", request?.url.toString())
            assertEquals("fetch-secret", request?.headers?.get("X-API-Key"))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            assertEquals(listOf("https://example.test/article"), body["urls"]?.jsonArray?.map { it.jsonPrimitive.content })
            assertEquals("markdown", body["format"]?.jsonPrimitive?.content)
            assertEquals(
                ScrapedSearchResultUrl(
                    "https://example.test/article",
                    "# Article\nBody",
                    ScrapedSearchMetadata(title = "Article", description = "A page", language = "en"),
                ),
                result.value.urls.single(),
            )
        } finally { client.close() }
    }

    @Test
    fun missingInputsOrCredentialsDoNotSendRequests() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = TinyfishSearchProvider(client, SearchCredentialProvider { null })
            assertEquals(
                "Tinyfish search query is required",
                assertIs<SearchProviderResult.Failure>(provider.search(SearchProviderRequest(buildJsonObject { put("query", "") }))).message,
            )
            assertEquals(
                "Tinyfish scrape URL is required",
                assertIs<SearchProviderResult.Failure>(provider.scrape(SearchProviderRequest(buildJsonObject { put("url", "") }))).message,
            )
            assertEquals(
                "Tinyfish API key is required",
                assertIs<SearchProviderResult.Failure>(provider.search(SearchProviderRequest(buildJsonObject { put("query", "query") }))).message,
            )
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun nonSuccessBodyIsNotExposedAndSseIsNotMistakenForJson() = runTest {
        var returnSse = false
        val secret = "provider-specific private diagnostic"
        val client = HttpClient(MockEngine {
            if (returnSse) respond("data: {\"results\":[]}\n\n", headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
            else respond(secret, HttpStatusCode.InternalServerError, headers = headersOf(HttpHeaders.ContentType, "text/plain"))
        })
        try {
            val provider = TinyfishSearchProvider(client, SearchCredentialProvider { "key" })
            val failure = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertTrue(failure.retryable)
            assertFalse(failure.message.contains(secret))
            assertEquals("Tinyfish request failed (HTTP 500)", failure.message)

            returnSse = true
            val invalidJson = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertEquals("Tinyfish search returned an invalid response", invalidJson.message)
        } finally { client.close() }
    }
}
