package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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

class ExaSearchProviderTest {
    @Test
    fun searchUsesAndroidExaOptionsAndMapsAnswerResultsAndImages() = runTest {
        var url = ""
        var authorization: String? = null
        var body = buildJsonObject { }
        var contentType: ContentType? = null
        val client = HttpClient(MockEngine { request ->
            url = request.url.toString()
            authorization = request.headers[HttpHeaders.Authorization]
            val textBody = request.body as TextContent
            contentType = textBody.contentType
            body = Json.parseToJsonElement(textBody.text).jsonObject
            respond(
                """{"output":{"content":"synthesized answer"},"results":[{"id":"id-1","title":"A title","url":"https://example.test/a","publishedDate":"2025-01-02","text":"body excerpt","image":"https://example.test/a.png","highlights":["highlight"]}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = ExaSearchProvider(client, SearchCredentialProvider { "exa-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject {
                        put("query", "Kotlin multiplatform")
                        put("type", "deep")
                        put("startPublishedDate", "2025-01-01")
                        put("includeDomains", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("kotlinlang.org")) })
                        put("maxAgeHours", 48)
                    },
                    commonOptions = SearchCommonOptions(resultSize = 7),
                ),
            ))

            assertEquals("https://api.exa.ai/search", url)
            assertEquals("Bearer exa-secret", authorization)
            assertEquals(ContentType.Application.Json, contentType)
            assertEquals("Kotlin multiplatform", body["query"]?.jsonPrimitive?.content)
            assertEquals(7, body["numResults"]?.jsonPrimitive?.content?.toInt())
            assertEquals("deep", body["type"]?.jsonPrimitive?.content)
            assertEquals("2025-01-01", body["startPublishedDate"]?.jsonPrimitive?.content)
            assertEquals("kotlinlang.org", body["includeDomains"]?.jsonArray?.single()?.jsonPrimitive?.content)
            assertEquals(48, body["contents"]?.jsonObject?.get("maxAgeHours")?.jsonPrimitive?.content?.toInt())
            assertEquals("synthesized answer", result.value.answer)
            assertEquals("body excerpt", result.value.items.single().text)
            assertEquals("2025-01-02", result.value.items.single().publishedDate)
            assertEquals(listOf("highlight"), result.value.items.single().highlights)
            assertEquals(listOf("https://example.test/a.png"), result.value.images)
        } finally { client.close() }
    }

    @Test
    fun scrapePostsUrlAndMapsContentMetadata() = runTest {
        var url = ""
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { request ->
            url = request.url.toString()
            body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond(
                """{"results":[{"id":"id-2","title":"Page title","url":"https://example.test/page","publishedDate":"2024-12-31","text":"full page text"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = ExaSearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("url", "https://example.test/page"); put("maxAgeHours", 24) },
                ),
            ))
            assertEquals("https://api.exa.ai/contents", url)
            assertEquals("https://example.test/page", body["urls"]?.jsonArray?.single()?.jsonPrimitive?.content)
            assertEquals(24, body["maxAgeHours"]?.jsonPrimitive?.content?.toInt())
            assertEquals("full page text", result.value.urls.single().content)
            assertEquals("Page title", result.value.urls.single().metadata?.title)
            assertEquals("2024-12-31", result.value.urls.single().metadata?.publishedDate)
        } finally { client.close() }
    }

    @Test
    fun missingQueryAndHttpFailureReturnContentFreeTypedFailures() = runTest {
        var requests = 0
        val secretBody = "private provider response"
        val client = HttpClient(MockEngine {
            requests++
            respond(secretBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = ExaSearchProvider(client, SearchCredentialProvider { "key" })
            val invalid = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", " ") }),
            ))
            assertFalse(invalid.retryable)
            assertEquals(0, requests)
            val limited = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            assertTrue(limited.retryable)
            assertFalse(limited.message.contains(secretBody))
            assertEquals(1, requests)
        } finally { client.close() }
    }
}
