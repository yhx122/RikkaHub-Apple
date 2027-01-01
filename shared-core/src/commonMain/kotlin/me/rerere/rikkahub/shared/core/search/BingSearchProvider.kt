package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ktor port of Android's unauthenticated Bing HTML search provider. */
class BingSearchProvider(
    private val client: HttpClient,
) : SearchProviderBoundary {
    override val name: String = "Bing"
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
            ?: return SearchProviderResult.Failure("Bing search query is required")
        return try {
            val response = client.get(URLBuilder(SEARCH_ENDPOINT).apply {
                parameters.append("q", query)
            }.build()) {
                header(HttpHeaders.Accept, "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                header(HttpHeaders.AcceptLanguage, "en-US,en;q=0.9")
                header(HttpHeaders.Referrer, SEARCH_ENDPOINT)
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Cookie, "SRCHHPGUSR=ULSR=1")
            }
            val status = response.status.value
            if (status !in 200..299) {
                SearchProviderResult.Failure("Bing search failed (HTTP $status)", retryable = status == 429 || status >= 500)
            } else {
                val items = parseBingResults(response.bodyAsText())
                if (items.isEmpty()) {
                    SearchProviderResult.Failure("Bing returned no search results", retryable = false)
                } else {
                    SearchProviderResult.Success(SearchResult(items = items))
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SearchProviderResult.Failure("Bing returned an invalid response")
        }
    }

    override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
        SearchProviderResult.Failure("Bing does not support scraping")

    private fun parseBingResults(html: String): List<SearchResultItem> = RESULT_BLOCK.findAll(html).mapNotNull { match ->
        val block = match.groupValues[1]
        val titleLink = TITLE_LINK.find(block) ?: return@mapNotNull null
        val url = decodeHtml(titleLink.groupValues[1]).trim().takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return@mapNotNull null
        val title = htmlText(titleLink.groupValues[2]).takeIf(String::isNotBlank) ?: return@mapNotNull null
        val snippet = CAPTION_TEXT.find(block)?.groupValues?.get(1)?.let(::htmlText).orEmpty()
        SearchResultItem(title = title, url = url, text = snippet)
    }.toList()

    private fun htmlText(value: String): String = decodeHtml(TAGS.replace(value, " ")).replace(WHITESPACE, " ").trim()

    private fun decodeHtml(value: String): String = ENTITY.replace(value) { match ->
        val entity = match.groupValues[1]
        when {
            entity == "amp" -> "&"
            entity == "lt" -> "<"
            entity == "gt" -> ">"
            entity == "quot" -> "\""
            entity == "apos" || entity == "#39" -> "'"
            entity == "nbsp" -> " "
            entity.startsWith("#x", ignoreCase = true) -> entity.drop(2).toIntOrNull(16)?.let(::codePointToString).orEmpty()
            entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let(::codePointToString).orEmpty()
            else -> match.value
        }
    }

    private fun codePointToString(codePoint: Int): String = runCatching { codePoint.toChar().toString() }.getOrDefault("")

    private companion object {
        const val SEARCH_ENDPOINT = "https://www.bing.com/search"
        const val USER_AGENT = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
        val RESULT_BLOCK = Regex("(?is)<li\\b(?=[^>]*\\bclass\\s*=\\s*['\"][^'\"]*\\bb_algo\\b)[^>]*>(.*?)</li\\s*>")
        val TITLE_LINK = Regex("(?is)<h2\\b[^>]*>\\s*<a\\b[^>]*href\\s*=\\s*['\"]([^'\"]+)['\"][^>]*>(.*?)</a>")
        val CAPTION_TEXT = Regex("(?is)<(?:div|span)\\b[^>]*\\bclass\\s*=\\s*['\"][^'\"]*\\bb_caption[^'\"]*['\"][^>]*>.*?<p\\b[^>]*>(.*?)</p>")
        val TAGS = Regex("(?is)<[^>]+>")
        val WHITESPACE = Regex("\\s+")
        val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|#39|amp|lt|gt|quot|apos|nbsp);")
    }
}
