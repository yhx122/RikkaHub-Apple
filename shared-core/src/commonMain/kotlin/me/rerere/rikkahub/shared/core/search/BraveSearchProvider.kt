package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor implementation of the original Brave web-search protocol. */
class BraveSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Brave"
    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("query")) })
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
            ?: return SearchProviderResult.Failure("Brave search query is required")
        val count = request.commonOptions.resultSize.coerceIn(1, 20)
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Brave credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Brave API key is required")

        return try {
            val response = client.get(URLBuilder(SEARCH_ENDPOINT).apply {
                parameters.append("q", query)
                parameters.append("count", count.toString())
            }.build()) {
                header(HttpHeaders.Accept, "application/json")
                header(SUBSCRIPTION_TOKEN_HEADER, apiKey)
            }
            if (response.status.value !in 200..299) {
                val status = response.status.value
                SearchProviderResult.Failure("Brave search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<BraveResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        items = result.web?.results.orEmpty().map { item ->
                            SearchResultItem(title = item.title, url = item.url, text = item.description.orEmpty())
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Brave returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Brave does not support scraping")

    @Serializable
    private data class BraveResponse(val web: BraveWebResults? = null)

    @Serializable
    private data class BraveWebResults(val results: List<BraveWebResult>? = null)

    @Serializable
    private data class BraveWebResult(val title: String, val url: String, val description: String? = null)

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.search.brave.com/res/v1/web/search"
        const val SUBSCRIPTION_TOKEN_HEADER = "X-Subscription-Token"
    }
}
