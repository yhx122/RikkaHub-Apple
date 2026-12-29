package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor implementation of the Android Tavily search request and response mapping. */
class TavilySearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) : SearchProviderBoundary {
    override val name: String = "Tavily"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", stringSchema("Concise web search query"))
            put("topic", buildJsonObject {
                put("type", "string")
                put("description", "Search topic")
                put("enum", buildJsonArray { listOf("general", "news", "finance").forEach { add(JsonPrimitive(it)) } })
            })
        })
    }

    // The Android adapter supports `/extract`, but that protocol is not yet part of the shared seam's
    // configured provider options; do not advertise a scrape tool that cannot preserve that behavior.
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("Tavily search query is required")
        val topic = request.parameters["topic"]?.jsonPrimitive?.contentOrNull ?: "general"
        if (topic !in TOPICS) return SearchProviderResult.Failure("Tavily search topic is invalid")
        val depth = request.serviceOptions["depth"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it in DEPTHS } ?: "advanced"
        val includeAnswer = request.serviceOptions["includeAnswer"]?.jsonPrimitive?.booleanOrNull ?: true
        val count = request.commonOptions.resultSize.coerceIn(1, 20)

        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Tavily credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Tavily API key is required")

        return try {
            val payload = buildJsonObject {
                put("query", query)
                put("max_results", count)
                put("search_depth", depth)
                put("topic", topic)
                put("include_answer", if (includeAnswer) JsonPrimitive("advanced") else JsonPrimitive(false))
                put("include_images", true)
            }
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Tavily search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<TavilyResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        answer = result.answer,
                        items = result.results.map { SearchResultItem(it.title, it.url, it.content) },
                        images = result.images,
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Tavily returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Tavily scraping is not available in the shared provider")

    @Serializable
    private data class TavilyResponse(
        val answer: String? = null,
        val images: List<String> = emptyList(),
        val results: List<TavilyResult> = emptyList(),
    )

    @Serializable
    private data class TavilyResult(val title: String, val url: String, val content: String)

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.tavily.com/search"
        val TOPICS = setOf("general", "news", "finance")
        val DEPTHS = setOf("basic", "advanced", "fast", "ultra-fast")
    }
}

private fun stringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}
