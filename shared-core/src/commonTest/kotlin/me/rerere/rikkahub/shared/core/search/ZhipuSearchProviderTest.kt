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

class ZhipuSearchProviderTest {
    @Test
    fun searchUsesSearchStdBearerRequestAndMapsResultContent() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"search_result":[{"title":"Zhipu result","link":"https://example.test/zhipu","content":"Useful evidence","icon":"https://example.test/icon.png","media":"example","refer":"ref"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(ZhipuSearchProvider(
                client,
                SearchCredentialProvider { "zhipu-key" },
            ).search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin & Compose") },
                    commonOptions = SearchCommonOptions(resultSize = 13),
                ),
            ))

            assertEquals("https://open.bigmodel.cn/api/paas/v4/web_search", request?.url.toString())
            assertEquals("Bearer zhipu-key", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            assertEquals("Kotlin & Compose", body["search_query"]?.jsonPrimitive?.content)
            assertEquals("search_std", body["search_engine"]?.jsonPrimitive?.content)
            assertEquals("13", body["count"]?.jsonPrimitive?.content)
            assertEquals(SearchResultItem("Zhipu result", "https://example.test/zhipu", "Useful evidence"), result.value.items.single())
        } finally { client.close() }
    }

    @Test
    fun missingQueryOrCredentialDoesNotSendRequest() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val provider = ZhipuSearchProvider(client, SearchCredentialProvider { null })
            val missingQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            assertEquals("Zhipu search query is required", missingQuery.message)
            val missingKey = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            assertEquals("Zhipu API key is required", missingKey.message)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun rateLimitIsRetryableWithoutExposingProviderBody() = runTest {
        val secretBody = "private provider response"
        val client = HttpClient(MockEngine {
            respond(secretBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val result = assertIs<SearchProviderResult.Failure>(ZhipuSearchProvider(
                client,
                SearchCredentialProvider { "key" },
            ).search(SearchProviderRequest(parameters = buildJsonObject { put("query", "query") })))
            assertTrue(result.retryable)
            assertEquals("Zhipu search failed (HTTP 429)", result.message)
            assertFalse(result.message.contains(secretBody))
        } finally { client.close() }
    }

    @Test
    fun scrapeIsNotAdvertisedOrRequested() = runTest {
        val client = HttpClient(MockEngine { error("Zhipu scrape must not send a request") })
        try {
            val provider = ZhipuSearchProvider(client, SearchCredentialProvider { "key" })
            assertEquals(null, provider.scrapeParameters)
            val result = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Zhipu does not support scraping", result.message)
        } finally { client.close() }
    }
}
