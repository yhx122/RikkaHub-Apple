package me.rerere.rikkahub.shared.core.search

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.RegisteredFunctionTool
import me.rerere.rikkahub.shared.core.tools.ToolExecutionPlan
import me.rerere.rikkahub.shared.core.tools.ToolExecutionResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SearchFunctionToolsTest {
    @Test
    fun preferredConfiguredProviderWinsAndMissingPreferenceUsesConfiguredFallback() {
        val exa = listOf("exa-tool")
        val brave = listOf("brave-tool")
        assertEquals(
            brave,
            SearchFunctionTools.preferredConfiguredProviderTools(
                "brave",
                Triple("exa", true, exa),
                Triple("brave", true, brave),
            ),
        )
        assertEquals(
            exa,
            SearchFunctionTools.preferredConfiguredProviderTools(
                "searxng",
                Triple("exa", true, exa),
                Triple("brave", false, brave),
            ),
        )
        assertEquals(
            emptyList(),
            SearchFunctionTools.preferredConfiguredProviderTools(
                "brave",
                Triple("exa", false, exa),
                Triple("brave", false, brave),
            ),
        )
    }

    @Test
    fun configuredKimiProviderCanBeSelectedAndExecutedByChatToolRegistry() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/v1/tools/search_pro", request.url.encodedPath)
            respond(
                """{"search_results":[{"title":"Kotlin","url":"https://kotlinlang.org","snippet":"Kotlin docs"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val kimiTools = SearchFunctionTools.createWhenAvailable(
                KimiSearchProvider(client, SearchCredentialProvider { "kimi-key" }),
                assistantEnabled = true,
                credentialAvailable = true,
            )
            val selected = SearchFunctionTools.firstConfiguredProviderTools(
                false to emptyList<RegisteredFunctionTool>(),
                false to emptyList<RegisteredFunctionTool>(),
                false to emptyList<RegisteredFunctionTool>(),
                true to kimiTools,
            )
            assertEquals(listOf("search_web", "scrape_web"), selected.map { it.definition.name })

            val registry = FunctionToolRegistry(selected)
            val result = assertIs<ToolExecutionResult.Success>(registry.execute(
                ChatPart.Tool("kimi-search", SearchFunctionTools.SEARCH_WEB, """{"query":"Kotlin"}"""),
            ))
            val output = Json.parseToJsonElement(result.outputJson).jsonObject
            assertEquals("Kotlin", output["items"]?.jsonArray?.single()?.jsonObject?.get("title")?.jsonPrimitive?.content)
            assertEquals("Kotlin docs", output["items"]?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun preferredConfiguredSerperProviderRunsThroughChatToolRegistry() = runTest {
        var endpoint = ""
        var apiKey: String? = null
        val client = HttpClient(MockEngine { request ->
            endpoint = request.url.toString()
            apiKey = request.headers["X-API-KEY"]
            respond(
                """{"answerBox":{"answer":"A direct answer"},"organic":[{"title":"Serper result","link":"https://example.test/serper","snippet":"Evidence"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val fallbackTools = SearchFunctionTools.create(
                BraveSearchProvider(client, SearchCredentialProvider { "brave-key" }),
            )
            val serperTools = SearchFunctionTools.createWhenAvailable(
                SerperSearchProvider(client, SearchCredentialProvider { "serper-key" }),
                assistantEnabled = true,
                credentialAvailable = true,
            )
            val selected = SearchFunctionTools.preferredConfiguredProviderTools(
                "serper",
                Triple("brave", true, fallbackTools),
                Triple("serper", true, serperTools),
            )
            val registry = FunctionToolRegistry(selected)
            val result = assertIs<ToolExecutionResult.Success>(registry.execute(
                ChatPart.Tool("serper-call", SearchFunctionTools.SEARCH_WEB, """{"query":"multiplatform search"}"""),
            ))
            val output = Json.parseToJsonElement(result.outputJson).jsonObject

            assertEquals("serper-call", result.callId)
            assertEquals("https://google.serper.dev/search", endpoint)
            assertEquals("serper-key", apiKey)
            assertEquals("A direct answer", output["answer"]?.jsonPrimitive?.content)
            assertEquals("Serper result", output["items"]?.jsonArray?.single()?.jsonObject?.get("title")?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun preferredBingProviderNeedsNoCredentialAndRunsThroughChatToolRegistry() = runTest {
        var endpoint = ""
        val client = HttpClient(MockEngine { request ->
            endpoint = request.url.toString()
            respond(
                """<li class="b_algo"><h2><a href="https://example.test/bing">Bing result</a></h2><div class="b_caption"><p>Snippet</p></div></li>""",
                headers = headersOf(HttpHeaders.ContentType, "text/html"),
            )
        })
        try {
            val serperTools = SearchFunctionTools.createWhenAvailable(
                SerperSearchProvider(client, SearchCredentialProvider { "serper-key" }),
                assistantEnabled = true,
                credentialAvailable = true,
            )
            val bingTools = SearchFunctionTools.createWhenAvailable(
                BingSearchProvider(client),
                assistantEnabled = true,
                credentialAvailable = true,
            )
            val selected = SearchFunctionTools.preferredConfiguredProviderTools(
                "bing",
                Triple("serper", true, serperTools),
                Triple("bing", true, bingTools),
            )
            val registry = FunctionToolRegistry(selected)
            val result = assertIs<ToolExecutionResult.Success>(registry.execute(
                ChatPart.Tool("bing-call", SearchFunctionTools.SEARCH_WEB, """{"query":"RikkaHub"}"""),
            ))
            val output = Json.parseToJsonElement(result.outputJson).jsonObject

            assertEquals("bing-call", result.callId)
            assertEquals("https://www.bing.com/search?q=RikkaHub", endpoint)
            assertEquals("Bing result", output["items"]?.jsonArray?.single()?.jsonObject?.get("title")?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun preferredZhipuProviderRunsThroughChatToolRegistry() = runTest {
        var endpoint = ""
        var apiKey: String? = null
        val client = HttpClient(MockEngine { request ->
            endpoint = request.url.toString()
            apiKey = request.headers[HttpHeaders.Authorization]
            respond(
                """{"search_result":[{"title":"Zhipu result","link":"https://example.test/zhipu","content":"Zhipu evidence"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val bingTools = SearchFunctionTools.create(BingSearchProvider(client))
            val zhipuTools = SearchFunctionTools.createWhenAvailable(
                ZhipuSearchProvider(client, SearchCredentialProvider { "zhipu-key" }),
                assistantEnabled = true,
                credentialAvailable = true,
            )
            val selected = SearchFunctionTools.preferredConfiguredProviderTools(
                "zhipu",
                Triple("bing", true, bingTools),
                Triple("zhipu", true, zhipuTools),
            )
            val registry = FunctionToolRegistry(selected)
            val result = assertIs<ToolExecutionResult.Success>(registry.execute(
                ChatPart.Tool("zhipu-call", SearchFunctionTools.SEARCH_WEB, """{"query":"Kotlin"}"""),
            ))
            val output = Json.parseToJsonElement(result.outputJson).jsonObject

            assertEquals("zhipu-call", result.callId)
            assertEquals("https://open.bigmodel.cn/api/paas/v4/web_search", endpoint)
            assertEquals("Bearer zhipu-key", apiKey)
            assertEquals("Zhipu result", output["items"]?.jsonArray?.single()?.jsonObject?.get("title")?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun searchToolsAreUnavailableUntilAssistantAndCredentialAreEnabled() {
        val provider = object : SearchProviderBoundary {
            override val name = "test"
            override val searchParameters = buildJsonObject { put("type", "object") }
            override val scrapeParameters = buildJsonObject { put("type", "object") }
            override suspend fun search(request: SearchProviderRequest) = SearchProviderResult.Success(SearchResult(items = emptyList()))
            override suspend fun scrape(request: SearchProviderRequest) = SearchProviderResult.Success(ScrapedSearchResult(emptyList()))
        }
        assertEquals(emptyList(), SearchFunctionTools.createWhenAvailable(provider, assistantEnabled = false, credentialAvailable = true))
        assertEquals(emptyList(), SearchFunctionTools.createWhenAvailable(provider, assistantEnabled = true, credentialAvailable = false))
        assertEquals(
            listOf(SearchFunctionTools.SEARCH_WEB, SearchFunctionTools.SCRAPE_WEB),
            SearchFunctionTools.createWhenAvailable(provider, assistantEnabled = true, credentialAvailable = true).map { it.definition.name },
        )
    }

    @Test
    fun searchAndScrapeFunctionCallsExecuteThroughRegistryAndReturnProviderResults() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            if (request.url.encodedPath.endsWith("/search")) {
                assertEquals("Kotlin multiplatform", body["query"]?.jsonPrimitive?.content)
                respond(
                    """{"output":{"content":"A current answer"},"results":[{"title":"Source","url":"https://example.test/source","text":"Evidence"}]}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                assertEquals("https://example.test/source", body["urls"]?.jsonArray?.single()?.jsonPrimitive?.content)
                respond(
                    """{"results":[{"title":"Source","url":"https://example.test/source","text":"Full page"}]}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        })
        try {
            val provider = ExaSearchProvider(client, SearchCredentialProvider { "key" })
            val registry = FunctionToolRegistry(SearchFunctionTools.create(provider, SearchCommonOptions(6)))
            assertEquals(listOf("search_web", "scrape_web"), registry.definitions.map { it.name })

            val searchCall = ChatPart.Tool("call-search", SearchFunctionTools.SEARCH_WEB, """{"query":"Kotlin multiplatform"}""")
            assertIs<ToolExecutionPlan.Automatic>(registry.prepare(searchCall))
            val search = assertIs<ToolExecutionResult.Success>(registry.execute(searchCall))
            assertEquals("call-search", search.callId)
            val searchOutput = Json.parseToJsonElement(search.outputJson).jsonObject
            assertEquals("A current answer", searchOutput["answer"]?.jsonPrimitive?.content)
            assertEquals(true, searchOutput["retrievedAt"]?.jsonPrimitive?.content?.isNotBlank())
            assertEquals("1", searchOutput["items"]?.jsonArray?.single()?.jsonObject?.get("index")?.jsonPrimitive?.content)
            assertEquals(6, searchOutput["items"]?.jsonArray?.single()?.jsonObject?.get("id")?.jsonPrimitive?.content?.length)

            val scrapeCall = ChatPart.Tool("call-scrape", SearchFunctionTools.SCRAPE_WEB, """{"url":"https://example.test/source"}""")
            val scrape = assertIs<ToolExecutionResult.Success>(registry.execute(scrapeCall))
            assertEquals("call-scrape", scrape.callId)
            assertEquals("Full page", Json.parseToJsonElement(scrape.outputJson).jsonObject["urls"]?.jsonArray?.single()?.jsonObject?.get("content")?.jsonPrimitive?.content)
            assertEquals(listOf("/search", "/contents"), paths)
        } finally {
            client.close()
        }
    }

    @Test
    fun malformedSearchArgumentsAreRejectedBeforeProviderCall() = runTest {
        var calls = 0
        val provider = object : SearchProviderBoundary {
            override val name = "test"
            override val searchParameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject { put("query", buildJsonObject { put("type", "string") }) })
            }
            override val scrapeParameters = null
            override suspend fun search(request: SearchProviderRequest): SearchProviderResult<SearchResult> {
                calls++
                return SearchProviderResult.Success(SearchResult(items = emptyList()))
            }
            override suspend fun scrape(request: SearchProviderRequest): SearchProviderResult<ScrapedSearchResult> =
                SearchProviderResult.Failure("unsupported")
        }
        val registry = FunctionToolRegistry(SearchFunctionTools.create(provider))
        assertEquals(
            me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Rejected(
                me.rerere.rikkahub.shared.core.tools.ToolExecutionProblem.INVALID_ARGUMENTS,
            ),
            registry.execute(ChatPart.Tool("bad", SearchFunctionTools.SEARCH_WEB, "[]")),
        )
        assertEquals(0, calls)
    }

    @Test
    fun exaValidationProviderErrorsAndOversizedResultsStayBoundedThroughRegistry() = runTest {
        var requests = 0
        val largeText = "x".repeat(130 * 1024)
        val client = HttpClient(MockEngine { request ->
            requests++
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            when (body["query"]?.jsonPrimitive?.content) {
                "upstream-failure" -> respond(
                    "private upstream response body",
                    status = HttpStatusCode.ServiceUnavailable,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
                "large-result" -> respond(
                    """{"results":[{"title":"Large","url":"https://example.test/large","text":"$largeText"}]}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> error("Unexpected query")
            }
        })
        try {
            val registry = FunctionToolRegistry(
                SearchFunctionTools.create(ExaSearchProvider(client, SearchCredentialProvider { "exa-key" })),
            )

            val invalid = assertIs<ToolExecutionResult.Success>(
                registry.execute(ChatPart.Tool("invalid-query", SearchFunctionTools.SEARCH_WEB, "{}")),
            )
            assertEquals("{\"error\":\"Search provider request failed\"}", invalid.outputJson)
            assertEquals(0, requests)

            val failed = assertIs<ToolExecutionResult.Success>(
                registry.execute(
                    ChatPart.Tool("failed-query", SearchFunctionTools.SEARCH_WEB, """{"query":"upstream-failure"}"""),
                ),
            )
            assertEquals("{\"error\":\"Search provider request failed\"}", failed.outputJson)
            kotlin.test.assertFalse(failed.outputJson.contains("private upstream response body"))

            val oversized = assertIs<ToolExecutionResult.Success>(
                registry.execute(
                    ChatPart.Tool("large-query", SearchFunctionTools.SEARCH_WEB, """{"query":"large-result"}"""),
                ),
            )
            assertEquals("{\"error\":\"tool_result_too_large\"}", oversized.outputJson)
            assertEquals(2, requests)
        } finally {
            client.close()
        }
    }
}
