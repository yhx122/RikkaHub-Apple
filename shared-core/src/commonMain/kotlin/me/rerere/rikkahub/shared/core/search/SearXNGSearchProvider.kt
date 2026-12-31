package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.request.basicAuth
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

/** Ktor adapter for a self-hosted SearXNG instance's JSON search endpoint. */
class SearXNGSearchProvider(
    private val client: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "SearXNG"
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
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_QUERY_LENGTH }
            ?: return SearchProviderResult.Failure("SearXNG query must be non-empty and at most 2048 characters")
        val baseUrl = optionalString(request.serviceOptions, "url")
            ?: return SearchProviderResult.Failure("SearXNG base URL is required")
        val endpoint = try {
            val base = URLBuilder(baseUrl.trim().trimEnd('/')).build()
            require(base.protocol.name == "https" || base.protocol.name == "http")
            require(base.host.isNotBlank() && base.user.isNullOrEmpty() && base.password.isNullOrEmpty())
            require(base.parameters.isEmpty() && base.fragment.isEmpty())
            val credentials = request.serviceOptions.credentials()
            require(credentials == null || base.protocol.name == "https")
            URLBuilder(baseUrl.trim().trimEnd('/') + "/search").apply {
                parameters.append("q", query)
                parameters.append("format", "json")
                optionalString(request.serviceOptions, "engines")?.let { parameters.append("engines", it) }
                optionalString(request.serviceOptions, "language")?.let { parameters.append("language", it) }
            }.build() to credentials
        } catch (_: Exception) {
            return SearchProviderResult.Failure("SearXNG base URL is invalid")
        }

        return try {
            val response = client.get(endpoint.first) {
                header(HttpHeaders.Accept, "application/json")
                endpoint.second?.let { (username, password) -> basicAuth(username, password) }
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("SearXNG search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val payload = json.decodeFromString<SearXNGResponse>(response.bodyAsText())
                val items = payload.results.asSequence()
                    .mapNotNull { result -> result.toSearchResultItem() }
                    .take(request.commonOptions.resultSize.coerceIn(0, MAX_RESULTS))
                    .toList()
                SearchProviderResult.Success(SearchResult(items = items))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("SearXNG returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("SearXNG does not support scraping")

    private fun SearXNGResult.toSearchResultItem(): SearchResultItem? {
        val safeUrl = url?.trim()?.takeIf(String::isNotEmpty)?.let { candidate ->
            runCatching { URLBuilder(candidate).build() }
                .getOrNull()
                ?.takeIf { (it.protocol.name == "https" || it.protocol.name == "http") && it.host.isNotBlank() }
                ?.takeIf { it.user.isNullOrEmpty() && it.password.isNullOrEmpty() }
                ?.toString()
        } ?: return null
        val normalizedTitle = title?.trim()?.ifEmpty { safeUrl } ?: safeUrl
        return SearchResultItem(title = normalizedTitle, url = safeUrl, text = content.orEmpty().trim())
    }

    private fun JsonObject.credentials(): Pair<String, String>? {
        val username = optionalString(this, "username")
        val password = optionalString(this, "password")
        if (username == null && password == null) return null
        require(!username.isNullOrEmpty() && !password.isNullOrEmpty())
        return username to password
    }

    private fun optionalString(options: JsonObject, name: String): String? =
        runCatching { options[name]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.getOrNull()

    @Serializable
    private data class SearXNGResponse(val results: List<SearXNGResult> = emptyList())

    @Serializable
    private data class SearXNGResult(
        val url: String? = null,
        val title: String? = null,
        val content: String? = null,
    )

    private companion object {
        const val MAX_QUERY_LENGTH = 2_048
        const val MAX_RESULTS = 20
    }
}
