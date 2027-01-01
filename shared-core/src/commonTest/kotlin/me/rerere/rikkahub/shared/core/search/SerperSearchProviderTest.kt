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

class SerperSearchProviderTest {
    @Test
    fun searchSendsOriginalSerperRequestAndMapsAnswerAndOrganicResults() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"answerBox":{"snippet":"Direct answer"},"knowledgeGraph":{"description":"Fallback"},"organic":[{"title":"Result","link":"https://example.test/page","snippet":"Excerpt"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = SerperSearchProvider(client, SearchCredentialProvider { "serper-key" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin & Compose") },
                    commonOptions = SearchCommonOptions(resultSize = 7),
                ),
            ))

            assertEquals("https://google.serper.dev/search", request?.url.toString())
            assertEquals("serper-key", request?.headers?.get("X-API-KEY"))
            assertEquals("application/json", request?.body.let { (it as TextContent).contentType.toString() })
            assertEquals("Kotlin & Compose", body["q"]?.jsonPrimitive?.content)
            assertEquals("7", body["num"]?.jsonPrimitive?.content)
            assertEquals("Direct answer", result.value.answer)
            assertEquals(SearchResultItem("Result", "https://example.test/page", "Excerpt"), result.value.items.single())
        } finally { client.close() }
    }

    @Test
    fun resultCountIsBoundedAndMissingQueryDoesNotSendRequest() = runTest {
        var requests = 0
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            requests++
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond("{}", headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
        })
        try {
            val provider = SerperSearchProvider(client, SearchCredentialProvider { "key" })
            assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            assertEquals(0, requests)

            assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "query") },
                    commonOptions = SearchCommonOptions(resultSize = 500),
                ),
            ))
            assertEquals("100", body["num"]?.jsonPrimitive?.content)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun rateLimitIsRetryableButProviderBodyIsNotExposed() = runTest {
        val responseSecret = "private provider response"
        val client = HttpClient(MockEngine {
            respond(responseSecret, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = SerperSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            assertTrue(result.retryable)
            assertEquals("Serper search failed (HTTP 429)", result.message)
            assertFalse(result.message.contains(responseSecret))
        } finally { client.close() }
    }

    @Test
    fun scrapeReportsUnsupportedWithoutMakingARequest() = runTest {
        val client = HttpClient(MockEngine { error("Serper scrape must not send a request") })
        try {
            val provider = SerperSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Serper does not support scraping", result.message)
        } finally { client.close() }
    }
}
