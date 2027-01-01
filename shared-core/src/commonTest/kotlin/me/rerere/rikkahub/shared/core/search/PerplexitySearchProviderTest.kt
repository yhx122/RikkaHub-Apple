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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PerplexitySearchProviderTest {
    @Test
    fun sendsOriginalSearchBodyAndMapsAnswerAndValidResults() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"answer":"Direct answer","results":[{"title":"First","url":"https://example.test/1","snippet":"Snippet"},{"title":"Second","url":"https://example.test/2","text":"Text fallback"},{"title":"Missing URL","snippet":"ignored"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = PerplexitySearchProvider(client, SearchCredentialProvider { "perplexity-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin") },
                    commonOptions = SearchCommonOptions(resultSize = 5),
                    serviceOptions = buildJsonObject {
                        put("maxTokens", 700)
                        put("maxTokensPerPage", 250)
                    },
                ),
            ))
            assertEquals("https://api.perplexity.ai/search", request?.url?.toString())
            assertEquals("Bearer perplexity-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(ContentType.Application.Json, (request?.body as TextContent).contentType)
            val body = (request?.body as TextContent).text
            assertTrue(body.contains("\"query\":\"Kotlin\""))
            assertTrue(body.contains("\"max_results\":5"))
            assertTrue(body.contains("\"max_tokens\":700"))
            assertTrue(body.contains("\"max_tokens_per_page\":250"))
            assertEquals("Direct answer", result.value.answer)
            assertEquals(listOf("First", "Second"), result.value.items.map { it.title })
            assertEquals(listOf("Snippet", "Text fallback"), result.value.items.map { it.text })
        } finally { client.close() }
    }

    @Test
    fun omitsNonPositiveOptionalTokenLimitsAndLimitsReturnedItems() = runTest {
        var request: HttpRequestData? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            respond(
                """{"results":[{"title":"One","url":"https://example.test/1"},{"title":"Two","url":"https://example.test/2"}]}""",
            )
        })
        try {
            val provider = PerplexitySearchProvider(client, SearchCredentialProvider { "key" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "query") },
                    commonOptions = SearchCommonOptions(resultSize = 1),
                    serviceOptions = buildJsonObject {
                        put("maxTokens", 0)
                        put("maxTokensPerPage", -2)
                    },
                ),
            ))
            val body = (request?.body as TextContent).text
            assertFalse(body.contains("max_tokens\""))
            assertFalse(body.contains("max_tokens_per_page"))
            assertEquals(1, result.value.items.size)
        } finally { client.close() }
    }

    @Test
    fun querySchemaScrapeSupportAndMissingCredentialsMatchOriginal() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val provider = PerplexitySearchProvider(client, SearchCredentialProvider { null })
            val querySchema = provider.searchParameters?.get("properties")?.jsonObject?.get("query")?.jsonObject
            assertEquals("string", querySchema?.get("type")?.jsonPrimitive?.content)
            assertNull(provider.scrapeParameters)
            val missingKey = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(parameters = buildJsonObject { put("query", "query") }),
            ))
            val scrape = assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(parameters = buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("Perplexity API key is required", missingKey.message)
            assertEquals("Perplexity does not support scraping", scrape.message)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun httpFailureDoesNotExposeBodyAndMarksRateLimitsAndServerErrorsRetryable() = runTest {
        var status = HttpStatusCode.TooManyRequests
        val client = HttpClient(MockEngine { respond("private response body", status = status) })
        try {
            val provider = PerplexitySearchProvider(client, SearchCredentialProvider { "key" })
            val request = SearchProviderRequest(parameters = buildJsonObject { put("query", "query") })
            val limited = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertTrue(limited.retryable)
            assertFalse(limited.message.contains("private response body"))
            status = HttpStatusCode.BadRequest
            val badRequest = assertIs<SearchProviderResult.Failure>(provider.search(request))
            assertFalse(badRequest.retryable)
        } finally { client.close() }
    }
}
