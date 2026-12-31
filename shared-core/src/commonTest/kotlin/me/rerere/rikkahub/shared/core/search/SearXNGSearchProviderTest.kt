package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SearXNGSearchProviderTest {
    @Test
    fun searchBuildsEncodedJsonRequestAndMapsOnlySafeResults() = runTest {
        var captured: HttpRequestData? = null
        val client = HttpClient(MockEngine { request ->
            captured = request
            respond(
                """{"results":[{"title":"  First source  ","url":"https://example.test/one","content":"  excerpt  "},{"title":"credential URL","url":"https://user:pass@example.test/private","content":"discard"},{"title":"Bad scheme","url":"javascript:alert(1)","content":"discard"},{"title":"Second source","url":"https://example.test/two","content":"second"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val provider = SearXNGSearchProvider(client)
            val result = assertIs<SearchProviderResult.Success<SearchResult>>(provider.search(
                SearchProviderRequest(
                    parameters = buildJsonObject { put("query", "Kotlin & Compose") },
                    commonOptions = SearchCommonOptions(10),
                    serviceOptions = buildJsonObject {
                        put("url", "https://search.example.test/searx/")
                        put("engines", "google,duckduckgo")
                        put("language", "en-US")
                    },
                ),
            ))
            assertEquals("https://search.example.test/searx/search", captured?.url?.let { "${it.protocol.name}://${it.host}${it.encodedPath}" })
            assertEquals("Kotlin & Compose", captured?.url?.parameters?.get("q"))
            assertEquals("json", captured?.url?.parameters?.get("format"))
            assertEquals("google,duckduckgo", captured?.url?.parameters?.get("engines"))
            assertEquals("en-US", captured?.url?.parameters?.get("language"))
            assertEquals("application/json", captured?.headers?.get(HttpHeaders.Accept))
            assertEquals(2, result.value.items.size)
            assertEquals("First source", result.value.items.first().title)
            assertEquals("https://example.test/one", result.value.items.first().url)
            assertEquals("excerpt", result.value.items.first().text)
            assertEquals("Second source", result.value.items.last().title)
        } finally { client.close() }
    }

    @Test
    fun basicAuthIsSentOnlyWithCompleteCredentialsOverHttps() = runTest {
        var captured: HttpRequestData? = null
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            captured = request
            respond("""{"results":[]}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val provider = SearXNGSearchProvider(client)
            val missingCredentials = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "search") },
                    serviceOptions = buildJsonObject { put("url", "https://search.example.test"); put("username", "user") },
                ),
            ))
            assertFalse(missingCredentials.retryable)
            val insecureBase = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "search") },
                    serviceOptions = buildJsonObject {
                        put("url", "http://search.example.test")
                        put("username", "user")
                        put("password", "password")
                    },
                ),
            ))
            assertFalse(insecureBase.retryable)
            assertEquals(0, requests)

            provider.search(
                SearchProviderRequest(
                    buildJsonObject { put("query", "search") },
                    serviceOptions = buildJsonObject {
                        put("url", "https://search.example.test")
                        put("username", "user")
                        put("password", "password")
                    },
                ),
            )
            assertEquals("Basic dXNlcjpwYXNzd29yZA==", captured?.headers?.get(HttpHeaders.Authorization))
        } finally { client.close() }
    }

    @Test
    fun invalidQueryOrBaseUrlMakesNoRequestAndHttpErrorsHideResponseBody() = runTest {
        var requests = 0
        val errorBody = "private server detail"
        val client = HttpClient(MockEngine {
            requests++
            respond(errorBody, HttpStatusCode.ServiceUnavailable)
        })
        try {
            val provider = SearXNGSearchProvider(client)
            val noQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", " ") }, serviceOptions = buildJsonObject { put("url", "https://search.example.test") }),
            ))
            assertFalse(noQuery.retryable)
            val longQuery = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "q".repeat(2_049)) }, serviceOptions = buildJsonObject { put("url", "https://search.example.test") }),
            ))
            assertFalse(longQuery.retryable)
            val badBase = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }, serviceOptions = buildJsonObject { put("url", "file:///tmp/search") }),
            ))
            assertFalse(badBase.retryable)
            assertEquals(0, requests)

            val unavailable = assertIs<SearchProviderResult.Failure>(provider.search(
                SearchProviderRequest(buildJsonObject { put("query", "query") }, serviceOptions = buildJsonObject { put("url", "https://search.example.test") }),
            ))
            assertTrue(unavailable.retryable)
            assertFalse(unavailable.message.contains(errorBody))
            assertEquals("SearXNG search failed (HTTP 503)", unavailable.message)
        } finally { client.close() }
    }

    @Test
    fun scrapeIsExplicitlyUnsupported() = runTest {
        val client = HttpClient(MockEngine { error("SearXNG has no scrape endpoint") })
        try {
            val result = assertIs<SearchProviderResult.Failure>(SearXNGSearchProvider(client).scrape(
                SearchProviderRequest(buildJsonObject { put("url", "https://example.test") }),
            ))
            assertEquals("SearXNG does not support scraping", result.message)
        } finally { client.close() }
    }
}
