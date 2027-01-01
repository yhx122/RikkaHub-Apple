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

class MetasoSearchProviderTest {
    @Test
    fun searchMatchesAndroidRequestAndMapsWebpages() = runTest {
        var request: HttpRequestData? = null
        var body: JsonObject? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text) as JsonObject
            respond(
                """{"credits":1,"searchParameters":{"q":"Kotlin","scope":"webpage","size":2},"webpages":[{"title":"One","link":"https://example.test/1","snippet":"First excerpt","score":"0.9","position":1,"date":"2025-01-01"},{"title":"Two","link":"https://example.test/2","snippet":null,"score":"0.8","position":2,"date":"2025-01-02"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(MetasoSearchProvider(
                client,
                SearchCredentialProvider { "metaso-secret" },
            ).search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin") },
                    commonOptions = SearchCommonOptions(2),
                ),
            )).value

            assertEquals("POST", request?.method?.value)
            assertEquals("https://metaso.cn/api/v1/search", request?.url.toString())
            assertEquals("Bearer metaso-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json.toString(), request?.headers?.get(HttpHeaders.Accept))
            assertEquals("Kotlin", body?.get("q")?.jsonPrimitive?.content)
            assertEquals("webpage", body?.get("scope")?.jsonPrimitive?.content)
            assertEquals("2", body?.get("size")?.jsonPrimitive?.content)
            assertEquals("false", body?.get("includeSummary")?.jsonPrimitive?.content)
            assertEquals(listOf("One", "Two"), result.items.map { it.title })
            assertEquals(listOf("https://example.test/1", "https://example.test/2"), result.items.map { it.url })
            assertEquals(listOf("First excerpt", ""), result.items.map { it.text })
            assertEquals(null, result.items.first().publishedDate)
        } finally { client.close() }
    }

    @Test
    fun missingQueryOrCredentialDoesNotCallServiceAndScrapeIsUnsupported() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = MetasoSearchProvider(client, SearchCredentialProvider { null })
            assertIs<SearchProviderResult.Failure>(provider.search(SearchProviderRequest(JsonObject(emptyMap()))))
            assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "Kotlin") }),
            ))
            assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals(0, requests)
            assertEquals(null, provider.scrapeParameters)
        } finally { client.close() }
    }

    @Test
    fun httpFailureIsClassifiedWithoutExposingResponseBody() = runTest {
        val privateBody = "account token and provider detail"
        val client = HttpClient(MockEngine { respond(privateBody, HttpStatusCode.TooManyRequests) })
        try {
            val failure = assertIs<SearchProviderResult.Failure>(MetasoSearchProvider(
                client,
                SearchCredentialProvider { "secret" },
            ).search(SearchProviderRequest(buildJsonObject { put("query", "Kotlin") })))
            assertEquals("Metaso search failed (HTTP 429)", failure.message)
            assertTrue(failure.retryable)
            assertFalse(failure.message.contains(privateBody))
        } finally { client.close() }
    }
}
