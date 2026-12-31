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

class KimiSearchProviderTest {
    @Test
    fun searchMapsKimiRequestAndRanksChunksLikeAndroid() = runTest {
        var captured: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { request ->
            captured = request
            body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond(
                """{"search_results":[{"title":"Kimi","url":"https://example.test","snippet":"","date":"2026-02-03","chunks":[{"text":"lower","score":0.1},{"text":"highest","score":0.9},{"text":"middle","score":0.4}]}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = KimiSearchProvider(client, SearchCredentialProvider { "kimi-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject {
                        put("query", "Kotlin multiplatform")
                        put("sites", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("kotlinlang.org")) })
                        put("start_date", "2025-01")
                        put("end_date", "2026-01-31")
                    },
                    commonOptions = SearchCommonOptions(99),
                    serviceOptions = buildJsonObject { put("baseUrl", "https://api.moonshot.ai/v1/") },
                ),
            ))
            assertEquals("https://api.moonshot.ai/v1/tools/search_pro", captured?.url.toString())
            assertEquals("Bearer kimi-secret", captured?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (captured?.body as TextContent).contentType)
            assertEquals("Kotlin multiplatform", body["text_query"]?.jsonPrimitive?.content)
            assertEquals(20, body["limit"]?.jsonPrimitive?.content?.toInt())
            assertEquals("kotlinlang.org", body["sites"]?.jsonArray?.single()?.jsonPrimitive?.content)
            val dates = body["time_window"]?.jsonObject
            assertEquals("2025-01", dates?.get("start")?.jsonPrimitive?.content)
            assertEquals("2026-01-31", dates?.get("end")?.jsonPrimitive?.content)
            assertEquals("highest", result.value.items.single().text)
            assertEquals(listOf("middle", "lower"), result.value.items.single().highlights)
            assertEquals("2026-02-03", result.value.items.single().publishedDate)
        } finally { client.close() }
    }

    @Test
    fun scrapeUsesKimiFetchAndReturnsMetadata() = runTest {
        var captured: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { request ->
            captured = request
            body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond(
                """{"url":"https://example.test/article","markdown":"# Article","title":"Article"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = KimiSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test/article") }),
            ))
            assertEquals("https://api.moonshot.cn/v1/tools/fetch", captured?.url.toString())
            assertEquals("https://example.test/article", body["url"]?.jsonPrimitive?.content)
            assertEquals("# Article", result.value.urls.single().content)
            assertEquals("Article", result.value.urls.single().metadata?.title)
        } finally { client.close() }
    }

    @Test
    fun rejectsInvalidInputAndDoesNotLeakProviderErrorBody() = runTest {
        var requests = 0
        val secretBody = "response contains sensitive data"
        val client = HttpClient(MockEngine {
            requests++
            respond(secretBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = KimiSearchProvider(client, SearchCredentialProvider { "key" })
            val missingQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", " ") }),
            ))
            assertFalse(missingQuery.retryable)
            val tooManySites = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject {
                    put("query", "search")
                    put("sites", kotlinx.serialization.json.buildJsonArray { repeat(6) { add(kotlinx.serialization.json.JsonPrimitive("$it.test")) } })
                }),
            ))
            assertFalse(tooManySites.retryable)
            val invalidUrl = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "file:///private/data") }),
            ))
            assertFalse(invalidUrl.retryable)
            assertEquals(0, requests)

            val failure = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "search") }),
            ))
            assertTrue(failure.retryable)
            assertFalse(failure.message.contains(secretBody))
            assertEquals("Kimi request failed (HTTP 429)", failure.message)
        } finally { client.close() }
    }
}
