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
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor adapter for the Android Firecrawl v2 search and scrape service. */
class FirecrawlSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Firecrawl"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic " +
                    "are written in: usually English for technology, science and international topics; the local language " +
                    "for region-specific topics such as local news, policies, communities or products. " +
                    "Keep proper nouns, product names and error messages verbatim.")
            })
            put("sources", buildJsonObject {
                put("type", "array")
                put("description", "Optional list of sources: `web`, `news`, default value is `web`")
                put("items", buildJsonObject { put("type", "string") })
            })
            put("categories", buildJsonObject {
                put("type", "array")
                put("description", "Optional list of categories to filter search results by: `github`, `research`, empty value means no filtering, default value is empty")
                put("items", buildJsonObject { put("type", "string") })
            })
        })
    }

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("url")) })
        put("properties", buildJsonObject {
            put("url", buildJsonObject { put("type", "string"); put("description", "URL to scrape") })
            put("onlyMainContent", buildJsonObject { put("type", "boolean"); put("description", "Whether to only scrape main content, default is true") })
        })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters.string("query")
            ?: return SearchProviderResult.Failure("Firecrawl search query is required")
        val sources = request.parameters.stringList("sources")
        val categories = request.parameters.stringList("categories")
        val body = buildJsonObject {
            put("query", query)
            put("limit", request.commonOptions.resultSize)
            sources?.takeIf { it.isNotEmpty() }?.let { values -> put("sources", jsonArray(values)) }
            categories?.takeIf { it.isNotEmpty() }?.let { values -> put("categories", jsonArray(values)) }
        }
        return call(request, SEARCH_ENDPOINT, body) { raw ->
            val data = json.decodeFromString<FirecrawlEnvelope>(raw).data
                ?: throw IllegalArgumentException("Firecrawl search response has no data")
            val result = json.decodeFromJsonElement<FirecrawlSearchResultData>(data)
            SearchResult(items = buildList {
                result.web.orEmpty().forEach { add(SearchResultItem(it.title, it.url, it.description)) }
                result.news.orEmpty().forEach {
                    add(SearchResultItem(it.title, it.url, "${it.snippet}\n${it.date}".trimIndent()))
                }
            })
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters.string("url")
            ?: return SearchProviderResult.Failure("Firecrawl scrape URL is required")
        val onlyMainContent = request.parameters.boolean("onlyMainContent") ?: true
        val body = buildJsonObject {
            put("url", url)
            put("onlyMainContent", onlyMainContent)
            put("maxAge", SCRAPE_MAX_AGE_MILLIS)
            put("parsers", buildJsonArray { })
            put("formats", buildJsonArray { add(JsonPrimitive("markdown")) })
        }
        return call(request, SCRAPE_ENDPOINT, body) { raw ->
            val envelope = json.decodeFromString<FirecrawlScrapeEnvelope>(raw)
            if (!envelope.success) throw IllegalArgumentException("Firecrawl scrape was unsuccessful")
            ScrapedSearchResult(
                urls = listOf(
                    ScrapedSearchResultUrl(
                        url = url,
                        content = envelope.data?.markdown.orEmpty(),
                    ),
                ),
            )
        }
    }

    private suspend fun <T> call(
        request: SearchProviderRequest,
        endpoint: String,
        body: JsonObject,
        decode: (String) -> T,
    ): SearchProviderResult<T> {
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Firecrawl credentials are unavailable")
        }
        return try {
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                if (apiKey != null) header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Firecrawl request failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                SearchProviderResult.Success(decode(response.bodyAsText()))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Firecrawl returned an invalid response")
        }
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }.getOrNull()

    private fun JsonObject.boolean(key: String): Boolean? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.toBoolean() }.getOrNull()

    private fun JsonObject.stringList(key: String): List<String>? = when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { element ->
            runCatching { element.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }.getOrNull()
        }
        is JsonPrimitive -> value.contentOrNull?.split(',')?.mapNotNull { it.trim().takeIf(String::isNotBlank) }
        else -> null
    }

    private fun jsonArray(values: List<String>) = buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

    @Serializable
    private data class FirecrawlEnvelope(val data: JsonObject? = null)

    @Serializable
    private data class FirecrawlSearchResultData(
        val web: List<FirecrawlWebItem>? = emptyList(),
        val news: List<FirecrawlNewsItem>? = emptyList(),
    )

    @Serializable
    private data class FirecrawlWebItem(val url: String, val title: String, val description: String)

    @Serializable
    private data class FirecrawlNewsItem(val title: String, val url: String, val snippet: String, val date: String)

    @Serializable
    private data class FirecrawlScrapeEnvelope(val success: Boolean = false, val data: FirecrawlScrapeData? = null)

    @Serializable
    private data class FirecrawlScrapeData(val markdown: String = "")

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.firecrawl.dev/v2/search"
        const val SCRAPE_ENDPOINT = "https://api.firecrawl.dev/v2/scrape"
        const val SCRAPE_MAX_AGE_MILLIS = 172_800_000
    }
}
