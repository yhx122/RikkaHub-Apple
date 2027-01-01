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
import kotlinx.serialization.SerialName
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

/** Ktor adapter for Android's DeepSeek web search and URL fetch service. */
class DeepSeekSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) : SearchProviderBoundary {
    override val name: String = "DeepSeek"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", QUERY_DESCRIPTION)
            })
        })
    }

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("url")) })
        put("properties", buildJsonObject {
            put("url", buildJsonObject { put("type", "string"); put("description", "URL to fetch") })
        })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("DeepSeek search query is required")
        val apiKey = resolveApiKey(request) ?: return SearchProviderResult.Failure("DeepSeek API key is required")
        val payload = buildJsonObject {
            put("query", query)
            put("count", request.commonOptions.resultSize.coerceIn(1, MAX_RESULTS))
        }
        return post(apiKey, SEARCH_ENDPOINT, payload) { body ->
            val response = json.decodeFromString<DeepSeekSearchResponse>(body)
            SearchResult(
                items = response.results.map { item ->
                    SearchResultItem(
                        title = item.title,
                        url = item.url,
                        text = item.summary.takeIf(String::isNotBlank) ?: item.snippet,
                        publishedDate = item.date,
                    )
                },
            )
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters["url"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("DeepSeek fetch URL is required")
        val apiKey = resolveApiKey(request) ?: return SearchProviderResult.Failure("DeepSeek API key is required")
        val payload = buildJsonObject { put("url", url) }
        return post(apiKey, FETCH_ENDPOINT, payload) { body ->
            val response = json.decodeFromString<DeepSeekFetchResponse>(body)
            ScrapedSearchResult(
                urls = listOf(
                    ScrapedSearchResultUrl(
                        url = url,
                        content = response.content,
                        metadata = response.title.takeIf(String::isNotBlank)?.let { ScrapedSearchMetadata(title = it) },
                    ),
                ),
            )
        }
    }

    private suspend fun resolveApiKey(request: SearchProviderRequest): String? = try {
        credentials.apiKey(request)?.takeIf(String::isNotBlank)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun <T> post(
        apiKey: String,
        endpoint: String,
        payload: JsonObject,
        decode: (String) -> T,
    ): SearchProviderResult<T> = try {
        val response = client.post(endpoint) {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Authorization, "Bearer $apiKey")
            setBody(json.encodeToString(JsonObject.serializer(), payload))
        }
        val status = response.status.value
        if (status !in 200..299) {
            SearchProviderResult.Failure("DeepSeek request failed (HTTP $status)", retryable = status == 429 || status >= 500)
        } else {
            SearchProviderResult.Success(decode(response.bodyAsText()))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        SearchProviderResult.Failure("DeepSeek returned an invalid response")
    }

    @Serializable
    private data class DeepSeekSearchResponse(val results: List<DeepSeekSearchItem> = emptyList())

    @Serializable
    private data class DeepSeekSearchItem(
        val title: String,
        val url: String,
        val snippet: String = "",
        val summary: String = "",
        @SerialName("site_name") val siteName: String? = null,
        val date: String? = null,
    )

    @Serializable
    private data class DeepSeekFetchResponse(val title: String = "", val content: String = "")

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.deepseek.com/v1/tools/search"
        const val FETCH_ENDPOINT = "https://api.deepseek.com/v1/tools/fetch"
        const val MAX_RESULTS = 50
        const val QUERY_DESCRIPTION = "Web query (1-128 characters). Supports site:, -site:, quoted phrases, lang:, after:, and before:."
    }
}
