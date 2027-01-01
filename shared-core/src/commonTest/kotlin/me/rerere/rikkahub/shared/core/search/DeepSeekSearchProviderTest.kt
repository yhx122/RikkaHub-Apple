package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DeepSeekSearchProviderTest {
    @Test
    fun searchUsesAndroidWireRequestAndMapsSummaryDateAndSnippetFallback() = runTest {
        var requestUrl = ""
        var authorization: String? = null
        var body: JsonObject? = null
        val client = HttpClient(MockEngine { request ->
            requestUrl = request.url.toString()
            authorization = request.headers[HttpHeaders.Authorization]
            body = Json.parseToJsonElement((request.body as TextContent).text) as JsonObject
            respond(
                """{"results":[{"title":"One","url":"https://example.test/1","snippet":"snippet","summary":"summary","date":"2025-02-01","site_name":"Example"},{"title":"Two","url":"https://example.test/2","snippet":"fallback"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = DeepSeekSearchProvider(client, SearchCredentialProvider { "secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "site:example.test Kotlin") },
                    commonOptions = SearchCommonOptions(70),
                ),
            )).value

            assertEquals("https://api.deepseek.com/v1/tools/search", requestUrl)
            assertEquals("Bearer secret", authorization)
            assertEquals("site:example.test Kotlin", body?.get("query")?.jsonPrimitive?.content)
            assertEquals("50", body?.get("count")?.jsonPrimitive?.content)
            assertEquals("summary", result.items[0].text)
            assertEquals("2025-02-01", result.items[0].publishedDate)
            assertEquals("fallback", result.items[1].text)
        } finally { client.close() }
    }

    @Test
    fun scrapePostsUrlAndMapsFetchedContentAndTitle() = runTest {
        var requestUrl = ""
        var body: JsonObject? = null
        val client = HttpClient(MockEngine { request ->
            requestUrl = request.url.toString()
            body = Json.parseToJsonElement((request.body as TextContent).text) as JsonObject
            respond("""{"title":"Fetched page","content":"Article body"}""")
        })
        try {
            val provider = DeepSeekSearchProvider(client, SearchCredentialProvider { "secret" })
            assertEquals(
                "https://api.deepseek.com/v1/tools/fetch",
                assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                    SearchProviderRequest(buildJsonObject { put("url", "https://example.test/page") }),
                )).value.let {
                    assertEquals("https://example.test/page", body?.get("url")?.jsonPrimitive?.content)
                    assertEquals("Fetched page", it.urls.single().metadata?.title)
                    assertEquals("Article body", it.urls.single().content)
                    requestUrl
                },
            )
        } finally { client.close() }
    }

    @Test
    fun missingInputsOrCredentialsDoNotCallService() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = DeepSeekSearchProvider(client, SearchCredentialProvider { null })
            assertIs<SearchProviderResult.Failure>(provider.search(SearchProviderRequest(JsonObject(emptyMap()))))
            assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals(0, requests)
            assertEquals("DeepSeek", provider.name)
            assertTrue(provider.scrapeParameters.containsKey("properties"))
        } finally { client.close() }
    }

    @Test
    fun retryableHttpFailureDoesNotExposeProviderBody() = runTest {
        val privateBody = "response contains private details"
        val client = HttpClient(MockEngine {
            respond(privateBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val failure = assertIs<SearchProviderResult.Failure>(DeepSeekSearchProvider(
                client,
                SearchCredentialProvider { "secret" },
            ).search(SearchProviderRequest(buildJsonObject { put("query", "query") })))
            assertEquals("DeepSeek request failed (HTTP 429)", failure.message)
            assertTrue(failure.retryable)
            assertFalse(failure.message.contains(privateBody))
        } finally { client.close() }
    }
}
