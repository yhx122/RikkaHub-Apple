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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Resolves credentials outside this provider; search-service tokens are never embedded in wire options. */
fun interface SearchCredentialProvider {
    suspend fun apiKey(request: SearchProviderRequest): String?
}

/** Ktor implementation of Android's Exa search and `/contents` scrape protocol. */
class ExaSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) : SearchProviderBoundary {
    override val name: String = "Exa"

    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", stringSchema("Concise web search query"))
            put("type", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { listOf("fast", "auto", "deep").forEach { add(JsonPrimitive(it)) } })
            })
            put("startPublishedDate", stringSchema("ISO-8601 lower bound on publication date"))
            put("endPublishedDate", stringSchema("ISO-8601 upper bound on publication date"))
            put("includeDomains", stringArraySchema())
            put("excludeDomains", stringArraySchema())
            put("maxAgeHours", buildJsonObject { put("type", "integer"); put("minimum", -1); put("maximum", 720) })
        })
    }

    override val scrapeParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("url")) })
        put("properties", buildJsonObject {
            put("url", stringSchema("Page URL to scrape"))
            put("maxAgeHours", buildJsonObject { put("type", "integer"); put("minimum", -1); put("maximum", 720) })
        })
    }

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val payload = try {
            searchRequestBody(request)
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Exa search parameters are invalid")
        }
        return call(request, SEARCH_ENDPOINT, payload) { body ->
            val data = json.decodeFromString<ExaResponse>(body)
            SearchResult(
                answer = data.output?.content,
                items = data.results.map { result ->
                    SearchResultItem(
                        title = result.title,
                        url = result.url,
                        text = result.text.orEmpty(),
                        publishedDate = result.publishedDate,
                        highlights = result.highlights.orEmpty(),
                    )
                },
                images = data.results.mapNotNull { it.image?.takeIf(String::isNotBlank) },
            )
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val payload = try {
            scrapeRequestBody(request)
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Exa scrape parameters are invalid")
        }
        return call(request, CONTENTS_ENDPOINT, payload) { body ->
            val data = json.decodeFromString<ExaResponse>(body)
            ScrapedSearchResult(
                urls = data.results.map { result ->
                    ScrapedSearchResultUrl(
                        url = result.url,
                        content = result.text.orEmpty(),
                        metadata = ScrapedSearchMetadata(
                            title = result.title,
                            publishedDate = result.publishedDate,
                        ),
                    )
                },
            )
        }
    }

    private suspend fun <T> call(
        request: SearchProviderRequest,
        endpoint: String,
        payload: JsonObject,
        decode: (String) -> T,
    ): SearchProviderResult<T> {
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Exa credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Exa API key is required")

        return try {
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            if (response.status.value !in 200..299) {
                val status = response.status.value
                return SearchProviderResult.Failure("Exa request failed (HTTP $status)", retryable = status == 429 || status >= 500)
            }
            val body = response.bodyAsText()
            SearchProviderResult.Success(decode(body))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Exa returned an invalid response")
        }
    }

    private fun searchRequestBody(request: SearchProviderRequest): JsonObject {
        val params = request.parameters
        val query = params["query"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("Search query is required")
        val maxAgeHours = maxAgeHours(params)
        val hasEvidenceOptions = hasOptionalString(params, "startPublishedDate") ||
            hasOptionalString(params, "endPublishedDate") || hasOptionalStringArray(params, "includeDomains") ||
            hasOptionalStringArray(params, "excludeDomains") || maxAgeHours != null
        return buildJsonObject {
            put("query", query)
            put("numResults", request.commonOptions.resultSize)
            put("type", params["type"]?.jsonPrimitive?.contentOrNull ?: "auto")
            putOptionalString(params, "startPublishedDate")?.let { put("startPublishedDate", it) }
            putOptionalString(params, "endPublishedDate")?.let { put("endPublishedDate", it) }
            putOptionalStringArray(params, "includeDomains")?.let { put("includeDomains", it) }
            putOptionalStringArray(params, "excludeDomains")?.let { put("excludeDomains", it) }
            put("contents", buildJsonObject {
                if (hasEvidenceOptions) {
                    put("text", buildJsonObject { put("maxCharacters", MAX_EVIDENCE_TEXT_CHARACTERS) })
                    put("highlights", buildJsonObject { put("maxCharacters", MAX_EVIDENCE_HIGHLIGHT_CHARACTERS) })
                } else put("text", true)
                maxAgeHours?.let { put("maxAgeHours", it) }
            })
        }
    }

    private fun scrapeRequestBody(request: SearchProviderRequest): JsonObject {
        val url = request.parameters["url"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("Scrape URL is required")
        return buildJsonObject {
            put("urls", buildJsonArray { add(JsonPrimitive(url)) })
            put("text", buildJsonObject { put("maxCharacters", MAX_EVIDENCE_TEXT_CHARACTERS) })
            maxAgeHours(request.parameters)?.let { put("maxAgeHours", it) }
        }
    }

    private fun putOptionalString(params: JsonObject, name: String): String? =
        runCatching { params[name]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }.getOrNull()

    private fun putOptionalStringArray(params: JsonObject, name: String): JsonArray? = runCatching {
        params[name]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }
            ?.takeIf { it.isNotEmpty() }?.let { values -> JsonArray(values.map { JsonPrimitive(it) }) }
    }.getOrNull()

    private fun hasOptionalString(params: JsonObject, name: String): Boolean = putOptionalString(params, name) != null
    private fun hasOptionalStringArray(params: JsonObject, name: String): Boolean = putOptionalStringArray(params, name) != null

    private fun maxAgeHours(params: JsonObject): Int? =
        runCatching { params["maxAgeHours"]?.jsonPrimitive?.intOrNull }.getOrNull()?.takeIf { it in -1..720 }

    private fun stringSchema(description: String) = buildJsonObject {
        put("type", "string")
        put("description", description)
    }

    private fun stringArraySchema() = buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject { put("type", "string") })
    }

    @Serializable
    private data class ExaResponse(
        val results: List<ExaResult>,
        val output: ExaOutput? = null,
    )

    @Serializable
    private data class ExaOutput(val content: String? = null)

    @Serializable
    private data class ExaResult(
        val title: String,
        val url: String,
        val publishedDate: String? = null,
        val text: String? = null,
        val image: String? = null,
        val highlights: List<String>? = null,
    )

    companion object {
        private const val SEARCH_ENDPOINT = "https://api.exa.ai/search"
        private const val CONTENTS_ENDPOINT = "https://api.exa.ai/contents"
        private const val MAX_EVIDENCE_TEXT_CHARACTERS = 8_000
        private const val MAX_EVIDENCE_HIGHLIGHT_CHARACTERS = 1_200
    }
}
