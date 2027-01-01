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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor implementation of Android's Bocha `/v1/web-search` service. */
class BochaSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Bocha"
    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", QUERY_DESCRIPTION)
            })
        })
    }
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("Bocha search query is required")
        val summary = request.serviceOptions["summary"]?.jsonPrimitive?.booleanOrNull ?: true
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Bocha credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Bocha API key is required")

        return try {
            val payload = buildJsonObject {
                put("query", query)
                put("summary", summary)
                put("count", request.commonOptions.resultSize)
            }
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Bocha search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<BochaResponse>(response.bodyAsText())
                if (result.code != 200) {
                    SearchProviderResult.Failure("Bocha API error: ${result.msg ?: "Unknown error"}")
                } else {
                    SearchProviderResult.Success(
                        SearchResult(
                            items = result.data?.webPages?.value.orEmpty().map { item ->
                                SearchResultItem(
                                    title = item.name,
                                    url = item.url,
                                    text = item.summary ?: item.snippet,
                                )
                            },
                        ),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Bocha returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Bocha does not support scraping")

    @Serializable
    private data class BochaResponse(
        val code: Int,
        @SerialName("log_id") val logId: String? = null,
        val msg: String? = null,
        val data: BochaData? = null,
    )

    @Serializable
    private data class BochaData(
        @SerialName("_type") val type: String? = null,
        val queryContext: BochaQueryContext? = null,
        val webPages: BochaWebPages? = null,
    )

    @Serializable
    private data class BochaQueryContext(val originalQuery: String)

    @Serializable
    private data class BochaWebPages(
        val webSearchUrl: String? = null,
        val totalEstimatedMatches: Long? = null,
        val value: List<BochaWebPage> = emptyList(),
        val someResultsRemoved: Boolean? = null,
    )

    @Serializable
    private data class BochaWebPage(
        val id: String? = null,
        val name: String,
        val url: String,
        val displayUrl: String? = null,
        val snippet: String,
        val summary: String? = null,
        val siteName: String? = null,
        val siteIcon: String? = null,
        val dateLastCrawled: String? = null,
        val cachedPageUrl: String? = null,
        val language: String? = null,
        val isFamilyFriendly: Boolean? = null,
        val isNavigational: Boolean? = null,
    )

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.bochaai.com/v1/web-search"
        const val QUERY_DESCRIPTION = "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic are written in: usually English for technology, science and international topics; the local language for region-specific topics such as local news, policies, communities or products. Keep proper nouns, product names and error messages verbatim."
    }
}
