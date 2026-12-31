package me.rerere.rikkahub.shared.core.search

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import me.rerere.rikkahub.shared.core.tools.RegisteredFunctionTool
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Exposes the selected search provider through the same allowlisted function registry as other tools. */
object SearchFunctionTools {
    const val SEARCH_WEB = "search_web"
    const val SCRAPE_WEB = "scrape_web"

    /** Mirrors the app's configured-provider priority while keeping selection testable in common code. */
    fun <T> firstConfiguredProviderTools(vararg candidates: Pair<Boolean, List<T>>): List<T> =
        candidates.firstOrNull { (configured, _) -> configured }?.second.orEmpty()

    /** Uses an explicit service choice when it is configured; otherwise keeps ordered fallback. */
    fun <T> preferredConfiguredProviderTools(
        preferredId: String?,
        vararg candidates: Triple<String, Boolean, List<T>>,
    ): List<T> = candidates.firstOrNull { (id, configured, _) -> id == preferredId && configured }?.third
        ?: firstConfiguredProviderTools(*candidates.map { it.second to it.third }.toTypedArray())

    /** Keeps advertised definitions and the executable allowlist aligned with assistant settings. */
    fun createWhenAvailable(
        provider: SearchProviderBoundary,
        assistantEnabled: Boolean,
        credentialAvailable: Boolean,
        commonOptions: SearchCommonOptions = SearchCommonOptions(),
        serviceOptions: JsonObject = JsonObject(emptyMap()),
        json: Json = Json,
    ): List<RegisteredFunctionTool> = if (assistantEnabled && credentialAvailable) {
        create(provider, commonOptions, serviceOptions, json)
    } else {
        emptyList()
    }

    fun create(
        provider: SearchProviderBoundary,
        commonOptions: SearchCommonOptions = SearchCommonOptions(),
        serviceOptions: JsonObject = JsonObject(emptyMap()),
        json: Json = Json,
    ): List<RegisteredFunctionTool> = buildList {
        provider.searchParameters?.let { schema ->
            add(
                RegisteredFunctionTool(
                    definition = OpenAiToolDefinition(
                        SEARCH_WEB,
                        "Search the web for current or specific information.",
                        json.encodeToString(JsonObject.serializer(), schema),
                    ),
                    // Search is read-only and mirrors Android's automatically executed search_web tool.
                    requiresApproval = { false },
                ) { arguments ->
                    when (val result = provider.search(SearchProviderRequest(arguments, commonOptions, serviceOptions))) {
                        is SearchProviderResult.Success -> searchOutput(result.value, json)
                        is SearchProviderResult.Failure -> searchFailureJson()
                    }
                },
            )
        }
        provider.scrapeParameters?.let { schema ->
            add(
                RegisteredFunctionTool(
                    definition = OpenAiToolDefinition(
                        SCRAPE_WEB,
                        "Read the contents of a specific web page.",
                        json.encodeToString(JsonObject.serializer(), schema),
                    ),
                    // Scraping is a read-only fetch and follows Android's automatic tool path.
                    requiresApproval = { false },
                ) { arguments ->
                    when (val result = provider.scrape(SearchProviderRequest(arguments, commonOptions, serviceOptions))) {
                        is SearchProviderResult.Success -> json.encodeToJsonElement(ScrapedSearchResult.serializer(), result.value).objectValue()
                        is SearchProviderResult.Failure -> searchFailureJson()
                    }
                },
            )
        }
    }

    private fun kotlinx.serialization.json.JsonElement.objectValue(): JsonObject =
        this as? JsonObject ?: error("Search result must encode as an object")

    private fun searchOutput(result: SearchResult, json: Json): JsonObject {
        val encoded = json.encodeToJsonElement(SearchResult.serializer(), result.copy(retrievedAt = Clock.System.now().toString())).objectValue()
        val items = encoded["items"]?.jsonArray ?: return encoded
        return JsonObject(encoded + ("items" to JsonArray(items.mapIndexed { index, item ->
            val fields = item.jsonObject.toMutableMap()
            fields["id"] = JsonPrimitive(Uuid.random().toString().take(6))
            fields["index"] = JsonPrimitive(index + 1)
            JsonObject(fields)
        })))
    }

    private fun searchFailureJson(): JsonObject = buildJsonObject {
        put("error", "Search provider request failed")
    }
}
