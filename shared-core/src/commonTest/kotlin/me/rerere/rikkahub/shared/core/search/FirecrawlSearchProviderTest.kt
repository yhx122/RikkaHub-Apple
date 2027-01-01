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

class FirecrawlSearchProviderTest {
    @Test
    fun searchSendsFirecrawlV2PayloadAndMapsWebAndNewsResults() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"data":{"web":[{"title":"Web result","url":"https://example.test/web","description":"Web description"}],"news":[{"title":"News result","url":"https://example.test/news","snippet":"News snippet","date":"2026-03-14"}]}}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = FirecrawlSearchProvider(client, SearchCredentialProvider { "firecrawl-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject {
                        put("query", "Kotlin Compose")
                        put("sources", kotlinx.serialization.json.buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive("web"))
                            add(kotlinx.serialization.json.JsonPrimitive("news"))
                        })
                        put("categories", "github, research")
                    },
                    commonOptions = SearchCommonOptions(resultSize = 8),
                ),
            ))

            assertEquals("https://api.firecrawl.dev/v2/search", request?.url.toString())
            assertEquals("Bearer firecrawl-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            assertEquals("Kotlin Compose", body["query"]?.jsonPrimitive?.content)
            assertEquals("8", body["limit"]?.jsonPrimitive?.content)
            assertEquals(listOf("web", "news"), body["sources"]?.jsonArray?.map { it.jsonPrimitive.content })
            assertEquals(listOf("github", "research"), body["categories"]?.jsonArray?.map { it.jsonPrimitive.content })
            assertEquals(
                listOf(
                    SearchResultItem("Web result", "https://example.test/web", "Web description"),
                    SearchResultItem("News result", "https://example.test/news", "News snippet\n2026-03-14"),
                ),
                result.value.items,
            )
        } finally { client.close() }
    }

    @Test
    fun scrapeSendsOriginalOptionsAndReturnsMarkdownForRequestedUrl() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"success":true,"data":{"markdown":"# Example\nReadable page"}}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = FirecrawlSearchProvider(client, SearchCredentialProvider { null })
            val result = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                SearchProviderRequest(
                    parameters = buildJsonObject {
                        put("url", "https://example.test/page")
                        put("onlyMainContent", false)
                    },
                ),
            ))

            assertEquals("https://api.firecrawl.dev/v2/scrape", request?.url.toString())
            assertEquals(null, request?.headers?.get(HttpHeaders.Authorization))
            assertEquals("https://example.test/page", body["url"]?.jsonPrimitive?.content)
            assertEquals("false", body["onlyMainContent"]?.jsonPrimitive?.content)
            assertEquals("172800000", body["maxAge"]?.jsonPrimitive?.content)
            assertEquals(0, body["parsers"]?.jsonArray?.size)
            assertEquals(listOf("markdown"), body["formats"]?.jsonArray?.map { it.jsonPrimitive.content })
            assertEquals(ScrapedSearchResultUrl("https://example.test/page", "# Example\nReadable page"), result.value.urls.single())
        } finally { client.close() }
    }

    @Test
    fun invalidInputAndFailedResponseDoNotExposeProviderBody() = runTest {
        var requests = 0
        var status = HttpStatusCode.InternalServerError
        val secretBody = "provider diagnostic with private data"
        val client = HttpClient(MockEngine {
            requests++
            respond(secretBody, status, headers = headersOf(HttpHeaders.ContentType, "text/plain"))
        })
        try {
            val provider = FirecrawlSearchProvider(client, SearchCredentialProvider { "key" })
            assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", " ") }),
            ))
            assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "") }),
            ))
            assertEquals(0, requests)

            val serverFailure = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "valid query") }),
            ))
            assertTrue(serverFailure.retryable)
            assertEquals("Firecrawl request failed (HTTP 500)", serverFailure.message)
            assertFalse(serverFailure.message.contains(secretBody))

            status = HttpStatusCode.BadRequest
            val rejected = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
            ))
            assertFalse(rejected.retryable)
            assertFalse(rejected.message.contains(secretBody))
        } finally { client.close() }
    }

    @Test
    fun unsuccessfulScrapePayloadIsReportedAsSafeFailure() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"success":false,"data":{"markdown":"sensitive body should not be returned"}}""")
        })
        try {
            val result = assertIs<SearchProviderResult.Failure>(FirecrawlSearchProvider(
                client,
                SearchCredentialProvider { "key" },
            ).scrape(SearchProviderRequest(buildJsonObject { put("url", "https://example.test") })))
            assertEquals("Firecrawl returned an invalid response", result.message)
            assertFalse(result.message.contains("sensitive"))
        } finally { client.close() }
    }
}
