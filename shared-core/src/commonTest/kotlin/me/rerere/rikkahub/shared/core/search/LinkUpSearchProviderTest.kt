package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LinkUpSearchProviderTest {
    @Test
    fun searchMatchesOriginalRequestAndMapsAnswerAndLimitedSources() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"answer":"A sourced answer","sources":[{"name":"First","url":"https://example.test/1","snippet":"One"},{"name":"Second","url":"https://example.test/2","snippet":"Two"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = LinkUpSearchProvider(client, SearchCredentialProvider { "linkup-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin") },
                    commonOptions = SearchCommonOptions(resultSize = 1),
                    serviceOptions = buildJsonObject { put("depth", "deep") },
                ),
            ))
            assertEquals("https://api.linkup.so/v1/search", request?.url?.toString())
            assertEquals("Bearer linkup-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            val body = (request?.body as TextContent).text
            assertTrue(body.contains("\"q\":\"Kotlin\""))
            assertTrue(body.contains("\"depth\":\"deep\""))
            assertTrue(body.contains("\"outputType\":\"sourcedAnswer\""))
            assertTrue(body.contains("\"includeImages\":\"false\""))
            assertEquals("A sourced answer", result.value.answer)
            assertEquals(listOf("First"), result.value.items.map { it.title })
        } finally { client.close() }
    }

    @Test
    fun scrapeMatchesOriginalFetchRequestAndReturnsMarkdown() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond("""{"markdown":"# Page\n\nBody"}""")
        })
        try {
            val provider = LinkUpSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test/page") }),
            ))
            assertEquals("https://api.linkup.so/v1/fetch", request?.url?.toString())
            assertEquals("Bearer key", request?.headers?.get(HttpHeaders.Authorization))
            val body = (request?.body as TextContent).text
            assertTrue(body.contains("\"url\":\"https://example.test/page\""))
            assertTrue(body.contains("\"includeRawHtml\":false"))
            assertTrue(body.contains("\"renderJs\":false"))
            assertTrue(body.contains("\"extractImages\":false"))
            assertEquals("https://example.test/page", result.value.urls.single().url)
            assertEquals("# Page\n\nBody", result.value.urls.single().content)
        } finally { client.close() }
    }

    @Test
    fun searchAndScrapeValidateInputsAndMissingCredentialsWithoutSendingRequests() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = LinkUpSearchProvider(client, SearchCredentialProvider { "key" })
            val missingQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            val missingUrl = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", " ") }),
            ))
            val missingKey = assertIs<SearchProviderResult.Failure>(LinkUpSearchProvider(client, SearchCredentialProvider { null }).search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            assertEquals("LinkUp search query is required", missingQuery.message)
            assertEquals("LinkUp scrape URL is required", missingUrl.message)
            assertEquals("LinkUp API key is required", missingKey.message)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun httpFailuresAreSanitizedAndRetryableForRateLimitOrServerErrors() = runTest {
        var status = HttpStatusCode.TooManyRequests
        var body = "private response"
        val client = HttpClient(MockEngine { respond(body, status = status) })
        try {
            val provider = LinkUpSearchProvider(client, SearchCredentialProvider { "key" })
            val request = SearchProviderRequest(parameters = buildJsonObject { put("query", "query") })
            val limited = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertTrue(limited.retryable)
            assertFalse(limited.message.contains(body))
            status = HttpStatusCode.BadRequest
            body = "changed private body"
            val badRequest = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertFalse(badRequest.retryable)
            assertFalse(badRequest.message.contains(body))
        } finally { client.close() }
    }
}
