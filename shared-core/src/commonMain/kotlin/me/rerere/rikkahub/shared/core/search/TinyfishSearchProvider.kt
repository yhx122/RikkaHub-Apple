package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor adapter for Tinyfish Search and Fetch; both services return complete JSON documents. */
class TinyfishSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Tinyfish"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic " +
                    "are written in: usually English for technology, science and international topics; the local language " +
                    "for region-specific topics such as local news, policies, communities or products. " +
                    "Keep proper nouns, product names and error messages verbatim.")
            })
            put("purpose", buildJsonObject {
                put("type", "string")
                put("description", "Optional. The goal the results will be used for. Improves result relevance.")
            })
        })
    }

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("url")) })
        put("properties", buildJsonObject {
            put("url", buildJsonObject { put("type", "string"); put("description", "url to scrape") })
        })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters.string("query")
            ?: return SearchProviderResult.Failure("Tinyfish search query is required")
        val purpose = request.parameters.string("purpose")?.takeIf(String::isNotBlank)
        val endpoint = URLBuilder(SEARCH_ENDPOINT).apply {
            parameters.append("query", query)
            purpose?.let { parameters.append("purpose", it) }
        }.build().toString()
        return call(request, "search") { apiKey ->
            val response = client.get(endpoint) { header(API_KEY_HEADER, apiKey) }
            decodeResponse(response.status.value, response.bodyAsText()) { raw ->
                val payload = json.decodeFromString<TinyfishSearchResponse>(raw)
                SearchResult(items = payload.results.map { SearchResultItem(it.title, it.url, it.snippet) })
            }
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters.string("url")
            ?: return SearchProviderResult.Failure("Tinyfish scrape URL is required")
        val body = buildJsonObject {
            put("urls", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(url)) })
            put("format", "markdown")
        }
        return call(request, "fetch") { apiKey ->
            val response = client.post(FETCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(API_KEY_HEADER, apiKey)
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
            decodeResponse(response.status.value, response.bodyAsText()) { raw ->
                val payload = json.decodeFromString<TinyfishFetchResponse>(raw)
                ScrapedSearchResult(
                    urls = payload.results.map {
                        ScrapedSearchResultUrl(
                            url = it.url,
                            content = it.text.orEmpty(),
                            metadata = ScrapedSearchMetadata(
                                title = it.title,
                                description = it.description,
                                language = it.language,
                            ),
                        )
                    },
                )
            }
        }
    }

    private suspend fun <T> call(
        request: SearchProviderRequest,
        operation: String,
        invoke: suspend (String) -> SearchProviderResult<T>,
    ): SearchProviderResult<T> {
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Tinyfish credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Tinyfish API key is required")
        return try {
            invoke(apiKey)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Tinyfish $operation returned an invalid response")
        }
    }

    private fun <T> decodeResponse(
        status: Int,
        body: String,
        decode: (String) -> T,
    ): SearchProviderResult<T> {
        if (status !in 200..299) {
            return SearchProviderResult.Failure(
                "Tinyfish request failed (HTTP $status)",
                retryable = status == 429 || status >= 500,
            )
        }
        return SearchProviderResult.Success(decode(body))
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }.getOrNull()

    @Serializable
    private data class TinyfishSearchResponse(
        val query: String? = null,
        val results: List<TinyfishSearchItem> = emptyList(),
        @SerialName("total_results") val totalResults: Int? = null,
        val page: Int? = null,
    )

    @Serializable
    private data class TinyfishSearchItem(
        val position: Int? = null,
        @SerialName("site_name") val siteName: String? = null,
        val title: String,
        val snippet: String = "",
        val url: String,
    )

    @Serializable
    private data class TinyfishFetchResponse(
        val results: List<TinyfishFetchItem> = emptyList(),
        val errors: List<TinyfishFetchError> = emptyList(),
    )

    @Serializable
    private data class TinyfishFetchItem(
        val url: String,
        @SerialName("final_url") val finalUrl: String? = null,
        val title: String? = null,
        val description: String? = null,
        val language: String? = null,
        val text: String? = null,
    )

    @Serializable
    private data class TinyfishFetchError(val url: String? = null, val error: String? = null)

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.search.tinyfish.ai"
        const val FETCH_ENDPOINT = "https://api.fetch.tinyfish.ai"
        const val API_KEY_HEADER = "X-API-Key"
    }
}
