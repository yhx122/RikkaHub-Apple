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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Ktor implementation of Android's Perplexity Search API. */
class PerplexitySearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Perplexity"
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
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = (request.parameters["query"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?: return SearchProviderResult.Failure("Perplexity search query is required")
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Perplexity credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Perplexity API key is required")

        return try {
            val payload = buildJsonObject {
                put("query", query)
                put("max_results", request.commonOptions.resultSize)
                request.serviceOptions.positiveInt("maxTokens")?.let { put("max_tokens", it) }
                request.serviceOptions.positiveInt("maxTokensPerPage")?.let { put("max_tokens_per_page", it) }
            }
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Perplexity search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<PerplexityResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        answer = result.answer,
                        items = result.results
                            .filter { !it.title.isNullOrBlank() && !it.url.isNullOrBlank() }
                            .take(request.commonOptions.resultSize.coerceAtLeast(0))
                            .map { item ->
                                SearchResultItem(
                                    title = item.title.orEmpty(),
                                    url = item.url.orEmpty(),
                                    text = item.snippet ?: item.text ?: "",
                                )
                            },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Perplexity returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Perplexity does not support scraping")

    private fun JsonObject.positiveInt(name: String): Int? =
        (this[name] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }

    @Serializable
    private data class PerplexityResponse(
        val answer: String? = null,
        val results: List<ResultItem> = emptyList(),
    ) {
        @Serializable
        data class ResultItem(
            val title: String? = null,
            val url: String? = null,
            val snippet: String? = null,
            @SerialName("text") val text: String? = null,
        )
    }

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.perplexity.ai/search"
        const val QUERY_DESCRIPTION = "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic are written in: usually English for technology, science and international topics; the local language for region-specific topics such as local news, policies, communities or products. Keep proper nouns, product names and error messages verbatim."
    }
}
