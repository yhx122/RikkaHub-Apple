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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DoubaoSearchProviderTest {
    @Test
    fun customModeSendsOriginalWebSearchPayloadAndPrefersSummary() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"ResponseMetadata":{"RequestId":"r"},"Result":{"WebResults":[{"Title":"Custom","Url":"https://example.test/custom","Snippet":"Snippet","Summary":"Summary"}]}}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = DoubaoSearchProvider(client, SearchCredentialProvider { "doubao-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin") },
                    commonOptions = SearchCommonOptions(resultSize = 100),
                    serviceOptions = buildJsonObject { put("mode", "custom") },
                ),
            ))
            assertEquals("https://open.feedcoopapi.com/search_api/web_search", request?.url?.toString())
            assertEquals("Bearer doubao-secret", request?.headers?.get(HttpHeaders.Authorization))
            val body = (request?.body as TextContent).text
            assertTrue(body.contains("\"Query\":\"Kotlin\""))
            assertTrue(body.contains("\"SearchType\":\"web\""))
            assertTrue(body.contains("\"Count\":50"))
            assertTrue(body.contains("\"QueryRewrite\":false"))
            assertEquals("Summary", result.value.items.single().text)
        } finally { client.close() }
    }

    @Test
    fun globalModeSendsOriginalLimitsAndMapsSnippetTextAndImages() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"ResponseMetadata":{"RequestId":"r"},"Result":{"Documents":[{"Url":"https://example.test/global","Title":"Global","Snippet":[{"Type":"text","Text":"First"},{"Type":"image","Image":{"ImageUrl":"https://example.test/image.png"}},{"Type":"text","Text":"Second"}]}],"ErrorCode":0,"ErrorMsg":""}}""",
            )
        })
        try {
            val provider = DoubaoSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "landscape") },
                    commonOptions = SearchCommonOptions(resultSize = 0),
                    serviceOptions = buildJsonObject { put("mode", "global") },
                ),
            ))
            assertEquals("https://open.feedcoopapi.com/search_api/global_search", request?.url?.toString())
            val body = (request?.body as TextContent).text
            assertTrue(body.contains("\"DocCount\":1"))
            assertTrue(body.contains("\"MaxSnippetLength\":300"))
            assertTrue(body.contains("\"MaxImageCountPerDoc\":1"))
            assertEquals("First\nSecond", result.value.items.single().text)
            assertEquals(listOf("https://example.test/image.png"), result.value.images)
        } finally { client.close() }
    }

    @Test
    fun missingQueryKeyAndUnsupportedScrapeDoNotCallTheService() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = DoubaoSearchProvider(client, SearchCredentialProvider { "key" })
            val missingQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            assertFalse(missingQuery.retryable)
            val missingKey = assertIs<SearchProviderResult.Failure>(DoubaoSearchProvider(client, SearchCredentialProvider { null }).search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            val scrape = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Doubao does not support scraping", scrape.message)
            assertEquals(0, requests)
            assertEquals("Doubao API key is required", missingKey.message)
        } finally { client.close() }
    }

    @Test
    fun serverErrorsAreRetryableOnlyForRateLimitsAndServerFailures() = runTest {
        var status = HttpStatusCode.TooManyRequests
        val client = HttpClient(MockEngine { respond("secret body", status = status) })
        try {
            val provider = DoubaoSearchProvider(client, SearchCredentialProvider { "key" })
            val request = SearchProviderRequest(parameters = buildJsonObject { put("query", "query") })
            val limited = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertTrue(limited.retryable)
            assertFalse(limited.message.contains("secret body"))
            status = HttpStatusCode.BadRequest
            val badRequest = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertFalse(badRequest.retryable)
        } finally { client.close() }
    }
}
