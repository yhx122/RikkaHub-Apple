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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Ktor implementation of Android's LinkUp search and `/fetch` scrape services. */
class LinkUpSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "LinkUp"
    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", QUERY_DESCRIPTION)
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
        val query = request.parameters.stringValue("query")?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("LinkUp search query is required")
        val depth = request.serviceOptions.stringValue("depth") ?: "standard"
        val apiKey = resolveApiKey(request) ?: return SearchProviderResult.Failure("LinkUp API key is required")
        return try {
            val payload = buildJsonObject {
                put("q", query)
                put("depth", depth)
                put("outputType", "sourcedAnswer")
                put("includeImages", "false")
            }
            val response = client.post(SEARCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("LinkUp search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<LinkUpSearchResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    SearchResult(
                        answer = result.answer,
                        items = result.sources.take(request.commonOptions.resultSize.coerceAtLeast(0)).map { source ->
                            SearchResultItem(title = source.name, url = source.url, text = source.snippet)
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("LinkUp returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> {
        val url = request.parameters.stringValue("url")?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("LinkUp scrape URL is required")
        val apiKey = resolveApiKey(request) ?: return SearchProviderResult.Failure("LinkUp API key is required")
        return try {
            val payload = buildJsonObject {
                put("url", url)
                put("includeRawHtml", false)
                put("renderJs", false)
                put("extractImages", false)
            }
            val response = client.post(FETCH_ENDPOINT) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("LinkUp fetch failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val result = json.decodeFromString<LinkUpFetchResponse>(response.bodyAsText())
                SearchProviderResult.Success(
                    ScrapedSearchResult(urls = listOf(ScrapedSearchResultUrl(url = url, content = result.markdown))),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("LinkUp returned an invalid fetch response")
        }
    }

    private suspend fun resolveApiKey(request: SearchProviderRequest): String? = try {
        credentials.apiKey(request)?.takeIf(String::isNotBlank)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.stringValue(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    @Serializable
    private data class LinkUpSearchResponse(val answer: String, val sources: List<Source>)

    @Serializable
    private data class Source(val name: String, val url: String, val snippet: String)

    @Serializable
    private data class LinkUpFetchResponse(val markdown: String)

    private companion object {
        const val SEARCH_ENDPOINT = "https://api.linkup.so/v1/search"
        const val FETCH_ENDPOINT = "https://api.linkup.so/v1/fetch"
        const val QUERY_DESCRIPTION = "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic are written in: usually English for technology, science and international topics; the local language for region-specific topics such as local news, policies, communities or products. Keep proper nouns, product names and error messages verbatim."
    }
}
