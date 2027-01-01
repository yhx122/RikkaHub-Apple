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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor adapter for the Android RikkaHub sourced-answer web search API. */
class RikkaHubSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "RikkaHub"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put(
                    "description",
                    "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic " +
                        "are written in: usually English for technology, science and international topics; the local language " +
                        "for region-specific topics such as local news, policies, communities or products. " +
                        "Keep proper nouns, product names and error messages verbatim.",
                )
            })
        })
    }

    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters.string("query")?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("RikkaHub search query is required")
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("RikkaHub credentials are unavailable")
        } ?: return SearchProviderResult.Failure("RikkaHub API key is required")
        val depth = request.serviceOptions.string("depth")?.takeIf(String::isNotBlank) ?: DEFAULT_DEPTH
        val body = buildJsonObject {
            put("q", query)
            put("depth", depth)
            put("outputType", "sourcedAnswer")
            put("includeImages", "false")
        }

        return try {
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("RikkaHub search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val payload = json.decodeFromString<RikkaHubSearchResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        answer = payload.answer,
                        items = payload.sources.take(request.commonOptions.resultSize).map {
                            SearchResultItem(title = it.name, url = it.url, text = it.snippet)
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("RikkaHub returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("RikkaHub does not support scraping")

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    @Serializable
    private data class RikkaHubSearchResponse(val answer: String, val sources: List<RikkaHubSource>)

    @Serializable
    private data class RikkaHubSource(val name: String, val url: String, val snippet: String)

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.rikka-ai.com/v1/search"
        const val DEFAULT_DEPTH = "standard"
    }
}
