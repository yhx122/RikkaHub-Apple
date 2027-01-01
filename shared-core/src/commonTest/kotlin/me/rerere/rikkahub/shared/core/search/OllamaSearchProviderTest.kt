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

class OllamaSearchProviderTest {
    @Test
    fun searchUsesOllamaDefaultEndpointAuthAndResultCountBounds() = runTest {
        var request: HttpRequestData? = null
        var body = buildJsonObject { }
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text).jsonObject
            respond(
                """{"results":[{"title":"Ollama result","url":"https://example.test","content":"Page content"}]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val provider = OllamaSearchProvider(client, SearchCredentialProvider { "ollama-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "local models") },
                    commonOptions = SearchCommonOptions(resultSize = 2),
                ),
            ))

            assertEquals("https://ollama.com/api/web_search", request?.url.toString())
            assertEquals("Bearer ollama-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals("local models", body["query"]?.jsonPrimitive?.content)
            assertEquals("5", body["max_results"]?.jsonPrimitive?.content)
            assertEquals(SearchResultItem("Ollama result", "https://example.test", "Page content"), result.value.items.single())
        } finally { client.close() }
    }

    @Test
    fun customLanBaseAndPathsAreUsedAndScrapeMapsContentAndTitle() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        var bodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { data ->
            requests += data
            bodies += (data.body as TextContent).text
            if (data.url.encodedPath.endsWith("/search-custom")) {
                respond("""{"results":[]}""")
            } else {
                respond("""{"title":"Local page","content":"# Local","links":["https://example.test/next"]}""")
            }
        })
        try {
            val provider = OllamaSearchProvider(client, SearchCredentialProvider { null })
            val options = buildJsonObject {
                put("baseUrl", "http://192.168.1.24:11434/custom/api")
                put("searchPath", "search-custom")
                put("scrapePath", "fetch-custom")
            }
            val searched = provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }, SearchCommonOptions(20), options),
            )
            assertIs<SearchProviderResult.Success<SearchResult>>(searched)
            assertEquals("http://192.168.1.24:11434/custom/api/search-custom", requests[0].url.toString())
            assertEquals(null, requests[0].headers[HttpHeaders.Authorization])
            assertEquals("10", Json.parseToJsonElement(bodies[0]).jsonObject["max_results"]?.jsonPrimitive?.content)

            val scraped = assertIs<SearchProviderResult.Success<ScrapedSearchResult>>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test/source") }, serviceOptions = options),
            ))
            assertEquals("http://192.168.1.24:11434/custom/api/fetch-custom", requests[1].url.toString())
            assertEquals("https://example.test/source", Json.parseToJsonElement(bodies[1]).jsonObject["url"]?.jsonPrimitive?.content)
            assertEquals(
                ScrapedSearchResultUrl("https://example.test/source", "# Local", ScrapedSearchMetadata(title = "Local page")),
                scraped.value.urls.single(),
            )
        } finally { client.close() }
    }

    @Test
    fun directPathOverridesAndSecureRemoteHttpPolicyAreApplied() = runTest {
        var requests = 0
        var endpoint = ""
        val client = HttpClient(MockEngine { request ->
            requests++
            endpoint = request.url.toString()
            respond("""{"results":[]}""")
        })
        try {
            val provider = OllamaSearchProvider(client, SearchCredentialProvider { "key" })
            val privateHttp = provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "query") },
                    serviceOptions = buildJsonObject { put("searchUrl", "http://localhost:11434/api/custom-search") },
                ),
            )
            assertIs<SearchProviderResult.Success<SearchResult>>(privateHttp)
            assertEquals("http://localhost:11434/api/custom-search", endpoint)

            val publicHttp = provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "query") },
                    serviceOptions = buildJsonObject { put("baseUrl", "http://search.example.com/api") },
                ),
            )
            assertEquals("Ollama service URL is invalid", assertIs<SearchProviderResult.Failure>(publicHttp).message)
            assertEquals(1, requests)

            val publicHttps = provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "query") },
                    serviceOptions = buildJsonObject { put("baseUrl", "https://search.example.com/api") },
                ),
            )
            assertIs<SearchProviderResult.Success<SearchResult>>(publicHttps)
            assertEquals("https://search.example.com/api/web_search", endpoint)
        } finally { client.close() }
    }

    @Test
    fun invalidInputAndHttpErrorsAreSafe() = runTest {
        var requests = 0
        val secretBody = "service error with local details"
        val client = HttpClient(MockEngine {
            requests++
            respond(secretBody, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = OllamaSearchProvider(client, SearchCredentialProvider { "key" })
            assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", " ") }),
            ))
            assertIs<SearchProviderResult.Failure>(provider.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "") }),
            ))
            assertEquals(0, requests)
            val failure = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }),
            ))
            assertTrue(failure.retryable)
            assertEquals("Ollama request failed (HTTP 429)", failure.message)
            assertFalse(failure.message.contains(secretBody))
        } finally { client.close() }
    }
}
