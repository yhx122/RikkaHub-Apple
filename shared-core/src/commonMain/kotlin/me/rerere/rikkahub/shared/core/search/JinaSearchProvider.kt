package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor adapter for Android 3.4.1's Jina search and Reader APIs. */
class JinaSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Jina"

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

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("url")) })
        put("properties", buildJsonObject {
            put("url", buildJsonObject {
                put("type", "string")
                put("description", "url to scrape")
            })
        })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters.string("query")?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("Jina search query is required")
        val body = buildJsonObject { put("q", query) }
        return call(request, "searchUrl", DEFAULT_SEARCH_URL, body, scrape = false) { raw ->
            val response = json.decodeFromString<JinaSearchResponse>(raw)
            SearchResult(
                items = response.data.take(request.commonOptions.resultSize.coerceAtLeast(0)).map { item ->
                    SearchResultItem(title = item.title, url = item.url, text = item.description)
                },
            )
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters.string("url")?.trim()
            ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            ?: return SearchProviderResult.Failure("Jina scrape URL must use HTTP or HTTPS")
        val body = buildJsonObject { put("url", url) }
        return call(request, "scrapeUrl", DEFAULT_SCRAPE_URL, body, scrape = true) { raw ->
            val data = json.decodeFromString<JinaScrapeResponse>(raw).data
            ScrapedSearchResult(
                urls = listOf(
                    ScrapedSearchResultUrl(
                        url = data.url,
                        content = data.content,
                        metadata = ScrapedSearchMetadata(title = data.title, description = data.description),
                    ),
                ),
            )
        }
    }

    private suspend fun <T> call(
        request: SearchProviderRequest,
        endpointOption: String,
        defaultEndpoint: String,
        body: JsonObject,
        scrape: Boolean,
        decode: (String) -> T,
    ): SearchProviderResult<T> {
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Jina credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Jina API key is required")
        val endpoint = endpoint(request.serviceOptions.string(endpointOption), defaultEndpoint)
            ?: return SearchProviderResult.Failure("Jina endpoint is invalid")

        return try {
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                if (scrape) header("X-Return-Format", "markdown")
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Jina request failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                SearchProviderResult.Success(decode(response.bodyAsText()))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Jina returned an invalid response")
        }
    }

    private fun endpoint(value: String?, fallback: String): String? {
        val raw = value?.trim()?.takeIf(String::isNotEmpty) ?: fallback
        return try {
            val parsed = URLBuilder(raw).build()
            raw.takeIf {
                (parsed.protocol.name == "https" || parsed.protocol.name == "http") &&
                    parsed.host.isNotBlank() && parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty()
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.trim() }.getOrNull()

    @Serializable
    private data class JinaSearchResponse(val code: Int = 0, val status: Int = 0, val data: List<JinaSearchItem> = emptyList())

    @Serializable
    private data class JinaSearchItem(
        val title: String,
        val url: String,
        val description: String,
        val content: String = "",
        val usage: JinaUsage? = null,
    )

    @Serializable
    private data class JinaScrapeResponse(val code: Int = 0, val status: Int = 0, val data: JinaScrapeData)

    @Serializable
    private data class JinaScrapeData(
        val title: String,
        val description: String = "",
        val url: String,
        val content: String,
        @SerialName("publishedTime") val publishedTime: String? = null,
        val usage: JinaUsage? = null,
    )

    @Serializable
    private data class JinaUsage(val tokens: Int)

    private companion object {
        const val DEFAULT_SEARCH_URL = "https://s.jina.ai/"
        const val DEFAULT_SCRAPE_URL = "https://r.jina.ai/"
    }
}
