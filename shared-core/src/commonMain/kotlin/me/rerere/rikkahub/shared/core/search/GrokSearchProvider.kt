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

/** Ktor implementation of Android 3.4.1's Grok Responses API web and X search. */
class GrokSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Grok"
    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", "The question to ask, can be a natural language question")
            })
        })
    }
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Grok credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Grok API key is required")
        val query = request.parameters["query"]?.jsonPrimitive?.contentOrNull
            ?: return SearchProviderResult.Failure("Grok search query is required")

        val model = request.serviceOptions.stringOption("model")?.takeIf(String::isNotBlank) ?: DEFAULT_MODEL
        val endpoint = request.serviceOptions.stringOption("customUrl")?.takeIf(String::isNotBlank) ?: DEFAULT_ENDPOINT
        if (!isHttpEndpoint(endpoint)) return SearchProviderResult.Failure("Grok endpoint must be a valid HTTP(S) URL")
        val systemPrompt = request.serviceOptions.stringOption("systemPrompt") ?: DEFAULT_SYSTEM_PROMPT

        val payload = buildJsonObject {
            put("model", model)
            put("input", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                add(buildJsonObject { put("role", "user"); put("content", query) })
            })
            put("tools", buildJsonArray {
                add(buildJsonObject { put("type", "web_search") })
                add(buildJsonObject { put("type", "x_search") })
            })
            put("store", false)
        }

        return try {
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Grok search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val decoded = json.decodeFromString<GrokResponse>(response.bodyAsText())
                val content = decoded.output.firstOrNull { it.type == "message" && it.role == "assistant" }
                    ?.content.orEmpty().firstOrNull { it.type == "output_text" }
                val items = content?.annotations.orEmpty()
                    .filter { it.type == "url_citation" && !it.url.isNullOrBlank() }
                    .distinctBy { it.url }
                    .take(request.commonOptions.resultSize.coerceAtLeast(0))
                    .map { annotation -> SearchResultItem(title = annotation.url.orEmpty(), url = annotation.url.orEmpty(), text = "") }
                SearchProviderResult.Success(SearchResult(answer = content?.text, items = items))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Grok returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Grok scraping is not supported")

    private fun isHttpEndpoint(value: String): Boolean = try {
        val parsed = URLBuilder(value).build()
        parsed.protocol.name in setOf("http", "https") && parsed.host.isNotBlank() &&
            parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty()
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun JsonObject.stringOption(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    @Serializable
    private data class GrokResponse(val output: List<GrokOutputItem> = emptyList())

    @Serializable
    private data class GrokOutputItem(
        val type: String,
        val role: String? = null,
        val status: String? = null,
        val content: List<GrokContent>? = null,
    )

    @Serializable
    private data class GrokContent(
        val type: String,
        val text: String? = null,
        val annotations: List<GrokAnnotation>? = null,
    )

    @Serializable
    private data class GrokAnnotation(
        val type: String,
        val url: String? = null,
        val title: String? = null,
        @SerialName("start_index") val startIndex: Int? = null,
        @SerialName("end_index") val endIndex: Int? = null,
    )

    private companion object {
        const val DEFAULT_ENDPOINT = "https://api.x.ai/v1/responses"
        const val DEFAULT_MODEL = "grok-4-1-fast-non-reasoning"
        const val DEFAULT_SYSTEM_PROMPT = "You are a helpful search assistant. Search the web to find accurate and up-to-date information for the user's query. Provide a comprehensive answer with citations."
    }
}
