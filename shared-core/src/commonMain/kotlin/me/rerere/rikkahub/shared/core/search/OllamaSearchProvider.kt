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

/** Ktor adapter for Ollama's web search/fetch API, with optional local endpoint overrides. */
class OllamaSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Ollama"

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
        })
    }

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("url")) })
        put("properties", buildJsonObject {
            put("url", buildJsonObject { put("type", "string"); put("description", "url to scrape") })
        })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val query = request.parameters.string("query")
            ?: return SearchProviderResult.Failure("Ollama search query is required")
        val endpoints = endpoints(request.serviceOptions)
            ?: return SearchProviderResult.Failure("Ollama service URL is invalid")
        val body = buildJsonObject {
            put("query", query)
            put("max_results", request.commonOptions.resultSize.coerceIn(MIN_RESULTS..MAX_RESULTS))
        }
        return call(request, endpoints.search, body) { raw ->
            val response = json.decodeFromString<OllamaSearchResponse>(raw)
            SearchResult(items = response.results.map { SearchResultItem(it.title, it.url, it.content) })
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters.string("url")
            ?: return SearchProviderResult.Failure("Ollama scrape URL is required")
        val endpoints = endpoints(request.serviceOptions)
            ?: return SearchProviderResult.Failure("Ollama service URL is invalid")
        val body = buildJsonObject { put("url", url) }
        return call(request, endpoints.scrape, body) { raw ->
            val response = json.decodeFromString<OllamaScrapeResponse>(raw)
            ScrapedSearchResult(
                urls = listOf(
                    ScrapedSearchResultUrl(
                        url = url,
                        content = response.content,
                        metadata = ScrapedSearchMetadata(title = response.title),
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
            return SearchProviderResult.Failure("Ollama credentials are unavailable")
        }
        return try {
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                if (apiKey != null) header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Ollama request failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                SearchProviderResult.Success(decode(response.bodyAsText()))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Ollama returned an invalid response")
        }
    }

    private fun endpoints(options: JsonObject): Endpoints? {
        val base = options.string("baseUrl")?.trim()?.trimEnd('/') ?: DEFAULT_BASE_URL
        val searchPath = options.string("searchPath")?.trim()?.trim('/') ?: DEFAULT_SEARCH_PATH
        val scrapePath = options.string("scrapePath")?.trim()?.trim('/') ?: DEFAULT_SCRAPE_PATH
        if (searchPath.isBlank() || scrapePath.isBlank()) return null
        val search = options.string("searchUrl")?.trim()?.takeIf(String::isNotEmpty) ?: "$base/$searchPath"
        val scrape = options.string("scrapeUrl")?.trim()?.takeIf(String::isNotEmpty) ?: "$base/$scrapePath"
        return if (search.isAllowedOllamaEndpoint() && scrape.isAllowedOllamaEndpoint()) Endpoints(search, scrape) else null
    }

    private fun String.isAllowedOllamaEndpoint(): Boolean {
        val url = try {
            URLBuilder(this).build()
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (url.host.isBlank() || !url.user.isNullOrEmpty() || !url.password.isNullOrEmpty()) return false
        return when (url.protocol.name.lowercase()) {
            "https" -> true
            "http" -> url.host.isAllowedLocalHttpHost()
            else -> false
        }
    }

    private fun String.isAllowedLocalHttpHost(): Boolean {
        val host = lowercase().removePrefix("[").removeSuffix("]")
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            !host.contains('.') && !host.contains(':')
        ) return true
        if (host == "::1" || host.startsWith("fc", ignoreCase = true) || host.startsWith("fd", ignoreCase = true) ||
            host.startsWith("fe80:", ignoreCase = true)
        ) return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 } ?: return false }
        return octets[0] == 10 || octets[0] == 127 ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 169 && octets[1] == 254)
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }.getOrNull()

    @Serializable
    private data class Endpoints(val search: String, val scrape: String)

    @Serializable
    private data class OllamaSearchResponse(val results: List<OllamaSearchResult>)

    @Serializable
    private data class OllamaSearchResult(val title: String, val url: String, val content: String)

    @Serializable
    private data class OllamaScrapeResponse(val title: String, val content: String, val links: List<String> = emptyList())

    private companion object {
        const val DEFAULT_BASE_URL = "https://ollama.com/api"
        const val DEFAULT_SEARCH_PATH = "web_search"
        const val DEFAULT_SCRAPE_PATH = "web_fetch"
        const val MIN_RESULTS = 5
        const val MAX_RESULTS = 10
    }
}
