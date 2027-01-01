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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor implementation of the Android Serper Google Search service. */
class SerperSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Serper"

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
            ?: return SearchProviderResult.Failure("Serper search query is required")
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Serper credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Serper API key is required")

        return try {
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(API_KEY_HEADER, apiKey)
                setBody(json.encodeToString(SerperRequest.serializer(), SerperRequest(
                    query,
                    request.commonOptions.resultSize.coerceIn(1, MAX_RESULTS),
                )))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure(
                    "Serper search failed (HTTP $status)",
                    retryable = status == 429 || status >= 500,
                )
            } else {
                val payload = json.decodeFromString<SerperResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        answer = payload.answerBox?.answer?.takeIf(String::isNotBlank)
                            ?: payload.answerBox?.snippet?.takeIf(String::isNotBlank)
                            ?: payload.knowledgeGraph?.description?.takeIf(String::isNotBlank),
                        items = payload.organic.mapNotNull { result ->
                            val title = result.title?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                            val url = result.link?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                            SearchResultItem(title = title, url = url, text = result.snippet.orEmpty())
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Serper returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Serper does not support scraping")

    @Serializable
    private data class SerperRequest(val q: String, val num: Int)

    @Serializable
    private data class SerperResponse(
        val answerBox: AnswerBox? = null,
        val knowledgeGraph: KnowledgeGraph? = null,
        val organic: List<OrganicResult> = emptyList(),
    )

    @Serializable
    private data class AnswerBox(val answer: String? = null, val snippet: String? = null)

    @Serializable
    private data class KnowledgeGraph(val description: String? = null)

    @Serializable
    private data class OrganicResult(val title: String? = null, val link: String? = null, val snippet: String? = null)

    private companion object {
        const val SEARCH_ENDPOINT = "https://google.serper.dev/search"
        const val API_KEY_HEADER = "X-API-KEY"
        const val MAX_RESULTS = 100
    }
}
