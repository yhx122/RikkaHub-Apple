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

/** Ktor implementation of Android's Doubao Global Search and Web Search APIs. */
class DoubaoSearchProvider(
    private val client: HttpClient,
    private val credentials: SearchCredentialProvider,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SearchProviderBoundary {
    override val name: String = "Doubao"
    override val searchParameters: JsonObject = buildJsonObject {
        put("type", "object")
        put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("query")) })
        put("properties", buildJsonObject {
            put("query", buildJsonObject {
                put("type", "string")
                put("description", QUERY_DESCRIPTION)
            })
        })
    }
    override val scrapeParameters: JsonObject? = null

    override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
        val queryElement = request.parameters["query"] as? JsonPrimitive
        val query = queryElement?.takeIf { it.isString }?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return SearchProviderResult.Failure("Doubao search query is required")
        val modeElement = request.serviceOptions["mode"]
        if (modeElement != null && (modeElement !is JsonPrimitive || !modeElement.isString)) {
            return SearchProviderResult.Failure("Doubao search mode is invalid")
        }
        val mode = when ((modeElement as? JsonPrimitive)?.contentOrNull ?: "custom") {
            "global" -> DoubaoSearchMode.GLOBAL
            "custom" -> DoubaoSearchMode.CUSTOM
            else -> return SearchProviderResult.Failure("Doubao search mode is invalid")
        }
        val apiKey = try {
            credentials.apiKey(request)?.takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SearchProviderResult.Failure("Doubao credentials are unavailable")
        } ?: return SearchProviderResult.Failure("Doubao API key is required")

        return try {
            val payload = when (mode) {
                DoubaoSearchMode.GLOBAL -> buildJsonObject {
                    put("Query", query)
                    put("DocCount", request.commonOptions.resultSize.coerceIn(1, 20))
                    put("MaxSnippetLength", 300)
                    put("MaxImageCountPerDoc", 1)
                }
                DoubaoSearchMode.CUSTOM -> buildJsonObject {
                    put("Query", query)
                    put("SearchType", "web")
                    put("Count", request.commonOptions.resultSize.coerceIn(1, 50))
                    put("QueryControl", buildJsonObject { put("QueryRewrite", false) })
                }
            }
            val endpoint = when (mode) {
                DoubaoSearchMode.GLOBAL -> GLOBAL_ENDPOINT
                DoubaoSearchMode.CUSTOM -> CUSTOM_ENDPOINT
            }
            val response = client.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(json.encodeToString(JsonObject.serializer(), payload))
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Doubao search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                SearchProviderResult.Success(parseResponse(mode, response.bodyAsText(), json))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: DoubaoApiException) {
            SearchProviderResult.Failure(failure.message ?: "Doubao API error")
        } catch (_: Exception) {
            SearchProviderResult.Failure("Doubao returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Doubao does not support scraping")

    private fun parseResponse(mode: DoubaoSearchMode, responseBody: String, json: Json): SearchResult = when (mode) {
        DoubaoSearchMode.GLOBAL -> {
            val response = json.decodeFromString<GlobalResponse>(responseBody)
            response.metadata.error?.let { throw DoubaoApiException(it.message ?: it.code ?: "Doubao API error") }
            val result = response.result ?: throw DoubaoApiException("Doubao response does not contain Result")
            if (result.errorCode != null && result.errorCode != 0) {
                throw DoubaoApiException(result.errorMsg ?: "Doubao API error #${result.errorCode}")
            }
            SearchResult(
                items = result.documents.map { document ->
                    SearchResultItem(
                        title = document.title,
                        url = document.url,
                        text = document.snippet.mapNotNull { it.text }.joinToString("\n"),
                    )
                },
                images = result.documents.flatMap { document ->
                    document.snippet.mapNotNull { it.image?.imageUrl }
                }.distinct(),
            )
        }
        DoubaoSearchMode.CUSTOM -> {
            val response = json.decodeFromString<CustomResponse>(responseBody)
            response.metadata.error?.let { throw DoubaoApiException(it.message ?: it.code ?: "Doubao API error") }
            val result = response.result ?: throw DoubaoApiException("Doubao response does not contain Result")
            SearchResult(
                items = result.webResults.map { item ->
                    SearchResultItem(
                        title = item.title,
                        url = item.url,
                        text = item.summary?.takeIf(String::isNotBlank) ?: item.snippet.orEmpty(),
                    )
                },
            )
        }
    }

    private enum class DoubaoSearchMode { GLOBAL, CUSTOM }

    private class DoubaoApiException(message: String) : IllegalStateException(message)

    @Serializable
    private data class ResponseMetadata(@SerialName("Error") val error: ApiError? = null)

    @Serializable
    private data class ApiError(
        @SerialName("Code") val code: String? = null,
        @SerialName("Message") val message: String? = null,
    )

    @Serializable
    private data class GlobalResponse(
        @SerialName("ResponseMetadata") val metadata: ResponseMetadata = ResponseMetadata(),
        @SerialName("Result") val result: GlobalResult? = null,
    )

    @Serializable
    private data class GlobalResult(
        @SerialName("Documents") val documents: List<GlobalDocument> = emptyList(),
        @SerialName("ErrorCode") val errorCode: Int? = null,
        @SerialName("ErrorMsg") val errorMsg: String? = null,
    )

    @Serializable
    private data class GlobalDocument(
        @SerialName("Url") val url: String,
        @SerialName("Title") val title: String,
        @SerialName("Snippet") val snippet: List<GlobalSnippet> = emptyList(),
    )

    @Serializable
    private data class GlobalSnippet(
        @SerialName("Text") val text: String? = null,
        @SerialName("Image") val image: GlobalImage? = null,
    )

    @Serializable
    private data class GlobalImage(@SerialName("ImageUrl") val imageUrl: String? = null)

    @Serializable
    private data class CustomResponse(
        @SerialName("ResponseMetadata") val metadata: ResponseMetadata = ResponseMetadata(),
        @SerialName("Result") val result: CustomResult? = null,
    )

    @Serializable
    private data class CustomResult(@SerialName("WebResults") val webResults: List<CustomWebResult> = emptyList())

    @Serializable
    private data class CustomWebResult(
        @SerialName("Title") val title: String,
        @SerialName("Url") val url: String,
        @SerialName("Snippet") val snippet: String? = null,
        @SerialName("Summary") val summary: String? = null,
    )

    private companion object {
        const val GLOBAL_ENDPOINT = "https://open.feedcoopapi.com/search_api/global_search"
        const val CUSTOM_ENDPOINT = "https://open.feedcoopapi.com/search_api/web_search"
        const val QUERY_DESCRIPTION = "Concise search keywords, not a full sentence. Write them in the language the best sources on the topic are written in: usually English for technology, science and international topics; the local language for region-specific topics such as local news, policies, communities or products. Keep proper nouns, product names and error messages verbatim."
    }
}
