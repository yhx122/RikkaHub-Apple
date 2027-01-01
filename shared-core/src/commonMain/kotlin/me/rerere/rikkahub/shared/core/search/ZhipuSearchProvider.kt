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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor implementation of Android's Zhipu `search_std` web-search service. */
class ZhipuSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Zhipu"
    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", "Concise web search query")
            })
        })
    }
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("Zhipu search query is required")
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Zhipu credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Zhipu API key is required")

        return try {
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(ZhipuRequest.serializer(), ZhipuRequest(
                    searchQuery = query,
                    searchEngine = SEARCH_ENGINE,
                    count = request.commonOptions.resultSize.coerceIn(1, MAX_RESULTS),
                )))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Zhipu search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<ZhipuResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        items = result.searchResult.mapNotNull { item ->
                            val title = item.title?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                            val url = item.link?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                            SearchResultItem(title = title, url = url, text = item.content.orEmpty())
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Zhipu returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Zhipu does not support scraping")

    @Serializable
    private data class ZhipuRequest(
        @SerialName("search_query") val searchQuery: String,
        @SerialName("search_engine") val searchEngine: String,
        val count: Int,
    )

    @Serializable
    private data class ZhipuResponse(@SerialName("search_result") val searchResult: List<ZhipuResult> = emptyList())

    @Serializable
    private data class ZhipuResult(
        val title: String? = null,
        val link: String? = null,
        val content: String? = null,
        val icon: String? = null,
        val media: String? = null,
        val refer: String? = null,
    )

    private companion object {
        const val SEARCH_ENDPOINT = "https://open.bigmodel.cn/api/paas/v4/web_search"
        const val SEARCH_ENGINE = "search_std"
        const val MAX_RESULTS = 50
    }
}
