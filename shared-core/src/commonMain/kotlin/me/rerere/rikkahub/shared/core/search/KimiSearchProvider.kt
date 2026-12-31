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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor adapter for Moonshot's Kimi Search Pro and Fetch endpoints. */
class KimiSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) : SearchProviderBoundary {
    override val name: String = "Kimi"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", stringSchema("Concise web search query"))
            put("sites", buildJsonObject {
                put("type", "array")
                put("description", "Optional domains to restrict results to (OR), at most 5")
                put("maxItems", 5)
                put("items", buildJsonObject { put("type", "string") })
            })
            put("start_date", stringSchema("Optional lower bound: YYYY, YYYY-MM or YYYY-MM-DD"))
            put("end_date", stringSchema("Optional upper bound: YYYY, YYYY-MM or YYYY-MM-DD"))
        })
    }

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("url")) })
        put("properties", buildJsonObject { put("url", stringSchema("Web page URL to fetch")) })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val body = try {
            searchBody(request)
        } catch (_: IllegalArgumentException) {
            return SearchProviderResult.Failure("Kimi search parameters are invalid")
        }
        return call(request, SEARCH_PATH, body) { raw ->
            val result = json.decodeFromString<KimiSearchResponse>(raw)
            SearchResult(items = result.searchResults.map { item ->
                val highlights = item.chunks.sortedByDescending { it.score }.map { it.text }.filter(String::isNotBlank)
                val snippetFallback = item.snippet.isBlank() && highlights.isNotEmpty()
                SearchResultItem(
                    title = item.title,
                    url = item.url,
                    text = if (snippetFallback) highlights.first() else item.snippet,
                    publishedDate = item.date.ifBlank { null },
                    highlights = if (snippetFallback) highlights.drop(1) else highlights,
                )
            })
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters["url"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            ?: return SearchProviderResult.Failure("Kimi fetch URL must use HTTP or HTTPS")
        val body = buildJsonObject { put("url", url) }
        return call(request, FETCH_PATH, body) { raw ->
            val result = json.decodeFromString<KimiFetchResponse>(raw)
            ScrapedSearchResult(listOf(
                ScrapedSearchResultUrl(
                    url = result.url.ifBlank { url },
                    content = result.markdown,
                    metadata = ScrapedSearchMetadata(title = result.title.ifBlank { null }),
                ),
            ))
        }
    }

    private suspend fun <T> call(
        request: SearchProviderRequest,
        path: String,
        body: JsonObject,
        decode: (String) -> T,
    ): SearchProviderResult<T> {
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Kimi credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Kimi API key is required")

        val endpoint = try {
            endpoint(request.serviceOptions, path)
        } catch (_: IllegalArgumentException) {
            return SearchProviderResult.Failure("Kimi base URL is invalid")
        }
        return try {
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Kimi request failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                SearchProviderResult.Success(decode(response.bodyAsText()))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Kimi returned an invalid response")
        }
    }

    private fun searchBody(request: SearchProviderRequest): JsonObject {
        val params = request.parameters
        val query = params["query"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("query is required")
        val sites = params["sites"]?.let { value ->
            runCatching { value.jsonArray.map { it.jsonPrimitive.content.trim() }.filter(String::isNotEmpty) }
                .getOrElse { throw IllegalArgumentException("sites must be strings") }
        }.orEmpty()
        require(sites.size <= MAX_SITES) { "at most five sites are supported" }
        val start = optionalString(params, "start_date")
        val end = optionalString(params, "end_date")
        return buildJsonObject {
            put("text_query", query)
            put("limit", request.commonOptions.resultSize.coerceIn(1, MAX_LIMIT))
            if (sites.isNotEmpty()) put("sites", buildJsonArray { sites.forEach { add(JsonPrimitive(it)) } })
            if (start != null || end != null) put("time_window", buildJsonObject {
                start?.let { put("start", it) }
                end?.let { put("end", it) }
            })
        }
    }

    private fun endpoint(serviceOptions: JsonObject, path: String): String {
        val base = optionalString(serviceOptions, "baseUrl")?.trim()?.trimEnd('/')
            ?.takeIf(String::isNotEmpty) ?: DEFAULT_BASE_URL
        val parsed = URLBuilder(base).build()
        require(parsed.protocol.name == "https" || parsed.protocol.name == "http")
        require(parsed.host.isNotBlank() && parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty())
        require(parsed.parameters.isEmpty() && parsed.fragment.isEmpty())
        return base + "/" + path
    }

    private fun optionalString(params: JsonObject, key: String): String? =
        runCatching { params[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.getOrNull()

    @Serializable
    private data class KimiSearchResponse(@SerialName("search_results") val searchResults: List<KimiSearchItem> = emptyList())

    @Serializable
    private data class KimiSearchItem(
        val title: String = "",
        val url: String,
        val snippet: String = "",
        val date: String = "",
        val chunks: List<KimiChunk> = emptyList(),
    )

    @Serializable
    private data class KimiChunk(val text: String = "", val score: Double = 0.0)

    @Serializable
    private data class KimiFetchResponse(val url: String = "", val markdown: String = "", val title: String = "")

    private companion object {
        const val DEFAULT_BASE_URL = "https://api.moonshot.cn/v1"
        const val SEARCH_PATH = "tools/search_pro"
        const val FETCH_PATH = "tools/fetch"
        const val MAX_LIMIT = 20
        const val MAX_SITES = 5
    }
}

private fun stringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}
