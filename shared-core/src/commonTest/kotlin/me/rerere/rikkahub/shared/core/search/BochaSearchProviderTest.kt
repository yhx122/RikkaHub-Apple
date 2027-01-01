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

class BochaSearchProviderTest {
    @Test
    fun searchUsesOriginalEndpointBearerPayloadAndMapsSummary() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"code":200,"log_id":"r","data":{"_type":"SearchResponse","queryContext":{"originalQuery":"cats"},"webPages":{"totalEstimatedMatches":1,"value":[{"name":"Cats","url":"https://example.test/cats","snippet":"short","summary":"long summary"}]}}}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = BochaSearchProvider(client, SearchCredentialProvider { "bocha-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "cats") },
                    commonOptions = SearchCommonOptions(resultSize = 13),
                    serviceOptions = buildJsonObject { put("summary", false) },
                ),
            ))
            assertEquals("https://api.bochaai.com/v1/web-search", request?.url?.toString())
            assertEquals("Bearer bocha-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            val body = (request?.body as TextContent).text
            assertTrue(body.contains("\"query\":\"cats\""))
            assertTrue(body.contains("\"summary\":false"))
            assertTrue(body.contains("\"count\":13"))
            assertEquals("long summary", result.value.items.single().text)
        } finally { client.close() }
    }

    @Test
    fun usesSnippetWhenSummaryIsNullAndHandlesMissingWebPages() = runTest {
        val responses = ArrayDeque(
            listOf(
                """{"code":200,"data":{"webPages":{"value":[{"name":"Fallback","url":"https://example.test/fallback","snippet":"snippet","summary":null}]}}}""",
                """{"code":200,"data":null}""",
            ),
        )
        val client = HttpClient(MockEngine { respond(responses.removeFirst()) })
        try {
            val provider = BochaSearchProvider(client, SearchCredentialProvider { "key" })
            val request = SearchProviderRequest(parameters = buildJsonObject { put("query", "query") })
            val first = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(request))
            val second = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(request))
            assertEquals("snippet", first.value.items.single().text)
            assertTrue(second.value.items.isEmpty())
        } finally { client.close() }
    }

    @Test
    fun missingQueryKeyAndScrapeDoNotCallService() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = BochaSearchProvider(client, SearchCredentialProvider { "key" })
            val missingQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            val missingKey = assertIs<SearchProviderResult.Failure>(BochaSearchProvider(client, SearchCredentialProvider { null }).search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            val scrape = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Bocha search query is required", missingQuery.message)
            assertEquals("Bocha API key is required", missingKey.message)
            assertEquals("Bocha does not support scraping", scrape.message)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun handlesApiAndHttpFailuresWithoutReturningResponseBody() = runTest {
        var status = HttpStatusCode.OK
        var body = """{"code":401,"msg":"invalid token"}"""
        val client = HttpClient(MockEngine { respond(body, status = status) })
        try {
            val provider = BochaSearchProvider(client, SearchCredentialProvider { "key" })
            val request = SearchProviderRequest(parameters = buildJsonObject { put("query", "query") })
            val apiError = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertEquals("Bocha API error: invalid token", apiError.message)
            status = HttpStatusCode.ServiceUnavailable
            body = "private response"
            val serverError = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertTrue(serverError.retryable)
            assertFalse(serverError.message.contains(body))
        } finally { client.close() }
    }
}
