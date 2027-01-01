package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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

class GrokSearchProviderTest {
    @Test
    fun sendsResponsesRequestAndMapsAssistantTextAndDistinctCitations() = runTest {
        var request: HttpRequestData? = null
        var body: JsonObject? = null
        val client = HttpClient(MockEngine { data ->
            request = data
            body = Json.parseToJsonElement((data.body as TextContent).text) as JsonObject
            respond(
                """{"output":[{"type":"message","role":"user","content":[{"type":"output_text","text":"ignored"}]},{"type":"message","role":"assistant","status":"completed","content":[{"type":"reasoning","text":"hidden"},{"type":"output_text","text":"Answer with sources","annotations":[{"type":"url_citation","url":"https://example.test/a","title":"A","start_index":0,"end_index":10},{"type":"url_citation","url":"https://example.test/a","title":"Duplicate","start_index":11,"end_index":20},{"type":"file_citation","url":"https://example.test/not-web"},{"type":"url_citation","url":" "}]}]}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = GrokSearchProvider(client, SearchCredentialProvider { "grok-secret" })
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Find recent sources") },
                    commonOptions = SearchCommonOptions(1),
                    serviceOptions = buildJsonObject {
                        put("model", "grok-test-model")
                        put("customUrl", "https://proxy.example.test/custom/responses")
                        put("systemPrompt", "Custom search behavior")
                    },
                ),
            )).value

            assertEquals("https://proxy.example.test/custom/responses", request?.url.toString())
            assertEquals("POST", request?.method?.value)
            assertEquals("Bearer grok-secret", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals("application/json", (request?.body as? TextContent)?.contentType?.toString())
            assertEquals("grok-test-model", body?.get("model")?.jsonPrimitive?.content)
            assertEquals("false", body?.get("store")?.jsonPrimitive?.content)
            val input = body?.get("input")?.jsonArray.orEmpty()
            assertEquals("system", input[0].jsonObject["role"]?.jsonPrimitive?.content)
            assertEquals("Custom search behavior", input[0].jsonObject["content"]?.jsonPrimitive?.content)
            assertEquals("user", input[1].jsonObject["role"]?.jsonPrimitive?.content)
            assertEquals("Find recent sources", input[1].jsonObject["content"]?.jsonPrimitive?.content)
            assertEquals(
                listOf("web_search", "x_search"),
                body?.get("tools")?.jsonArray?.map { it.jsonObject["type"]?.jsonPrimitive?.content },
            )
            assertEquals("Answer with sources", result.answer)
            assertEquals(1, result.items.size)
            assertEquals("https://example.test/a", result.items.single().url)
            assertEquals("https://example.test/a", result.items.single().title)
            assertEquals("", result.items.single().text)
        } finally { client.close() }
    }

    @Test
    fun usesAndroidDefaultModelEndpointAndPrompt() = runTest {
        var requestUrl = ""
        var body: JsonObject? = null
        val client = HttpClient(MockEngine { data ->
            requestUrl = data.url.toString()
            body = Json.parseToJsonElement((data.body as TextContent).text) as JsonObject
            respond("""{"output":[]}""")
        })
        try {
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(GrokSearchProvider(
                client,
                SearchCredentialProvider { "key" },
            ).search(SearchProviderRequest(buildJsonObject { put("query", "hello") })))
            assertEquals("https://api.x.ai/v1/responses", requestUrl)
            assertEquals("grok-4-1-fast-non-reasoning", body?.get("model")?.jsonPrimitive?.content)
            assertTrue(body?.get("input")?.jsonArray?.get(0)?.jsonObject?.get("content")?.jsonPrimitive?.content.orEmpty().contains("accurate and up-to-date information"))
            assertEquals(null, result.value.answer)
            assertTrue(result.value.items.isEmpty())
        } finally { client.close() }
    }

    @Test
    fun requiresKeyAndQueryAndDoesNotAdvertiseScrape() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("{}")
        })
        try {
            val noKey = GrokSearchProvider(client, SearchCredentialProvider { null })
            assertEquals("Grok API key is required", assertIs<SearchProviderResult.Failure>(noKey.search(
                SearchProviderRequest(buildJsonObject { put("query", "hello") }),
            )).message)
            val withKey = GrokSearchProvider(client, SearchCredentialProvider { "key" })
            assertEquals("Grok search query is required", assertIs<SearchProviderResult.Failure>(withKey.search(
                SearchProviderRequest(JsonObject(emptyMap())),
            )).message)
            assertEquals(null, withKey.scrapeParameters)
            assertIs<SearchProviderResult.Failure>(withKey.scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun rejectsInvalidCustomEndpointBeforeSendingKeyAndHidesHttpErrorBody() = runTest {
        var requests = 0
        val secretResponse = "private provider details"
        val client = HttpClient(MockEngine {
            requests++
            respond(secretResponse, HttpStatusCode.TooManyRequests)
        })
        try {
            val provider = GrokSearchProvider(client, SearchCredentialProvider { "secret" })
            val invalidEndpoint = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "hello") },
                    serviceOptions = buildJsonObject { put("customUrl", "ftp://untrusted.example/responses") },
                ),
            ))
            assertEquals(0, requests)
            assertTrue(invalidEndpoint.message.contains("HTTP(S)"))

            val httpFailure = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "hello") }),
            ))
            assertEquals(1, requests)
            assertTrue(httpFailure.retryable)
            assertEquals("Grok search failed (HTTP 429)", httpFailure.message)
            assertFalse(httpFailure.message.contains(secretResponse))
        } finally { client.close() }
    }
}
