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

/** Ktor adapter matching the Android Metaso webpage search request. */
class MetasoSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) : SearchProviderBoundary {
    override val name: String = "Metaso"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", "Concise web search query")
            })
        })
    }
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull
            ?: return SearchProviderResult.Failure("Metaso search query is required")
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Metaso credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Metaso API key is required")

        return try {
            val payload = buildJsonObject {
                put("q", query)
                put("scope", "webpage")
                put("size", request.commonOptions.resultSize)
                put("includeSummary", false)
            }
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Metaso search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<MetasoSearchResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        items = result.webpages.map { webpage ->
                            SearchResultItem(
                                title = webpage.title,
                                url = webpage.link,
                                text = webpage.snippet.orEmpty(),
                            )
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Metaso returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Metaso scraping is not supported")

    @Serializable
    private data class MetasoSearchResponse(val webpages: List<MetasoWebpage> = emptyList())

    @Serializable
    private data class MetasoWebpage(
        val title: String,
        val link: String,
        val snippet: String? = null,
    )

    private companion object {
        const val SEARCH_ENDPOINT = "https://metaso.cn/api/v1/search"
    }
}
