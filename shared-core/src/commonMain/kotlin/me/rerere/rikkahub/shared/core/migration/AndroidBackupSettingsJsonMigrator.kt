package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlin.uuid.Uuid

/** Pure JSON equivalent of Android SettingsJsonMigrator V1–V5 for backup snapshots. */
object AndroidBackupSettingsJsonMigrator {
    private val partTypeMapping = mapOf(
        "Text" to "text", "UIMessagePart.Text" to "text", "me.rerere.ai.ui.UIMessagePart.Text" to "text",
        "Image" to "image", "UIMessagePart.Image" to "image", "me.rerere.ai.ui.UIMessagePart.Image" to "image",
        "Video" to "video", "UIMessagePart.Video" to "video", "me.rerere.ai.ui.UIMessagePart.Video" to "video",
        "Audio" to "audio", "UIMessagePart.Audio" to "audio", "me.rerere.ai.ui.UIMessagePart.Audio" to "audio",
        "Document" to "document", "UIMessagePart.Document" to "document", "me.rerere.ai.ui.UIMessagePart.Document" to "document",
        "Reasoning" to "reasoning", "UIMessagePart.Reasoning" to "reasoning", "me.rerere.ai.ui.UIMessagePart.Reasoning" to "reasoning",
        "Search" to "search", "UIMessagePart.Search" to "search", "me.rerere.ai.ui.UIMessagePart.Search" to "search",
        "ToolCall" to "tool_call", "UIMessagePart.ToolCall" to "tool_call", "me.rerere.ai.ui.UIMessagePart.ToolCall" to "tool_call",
        "ToolResult" to "tool_result", "UIMessagePart.ToolResult" to "tool_result", "me.rerere.ai.ui.UIMessagePart.ToolResult" to "tool_result",
        "Tool" to "tool", "UIMessagePart.Tool" to "tool", "me.rerere.ai.ui.UIMessagePart.Tool" to "tool",
    )

    /** Returns the exact original text for invalid JSON or a non-object root, like Android. */
    fun migrate(settingsJson: String): String = runCatching {
        val root = Json.parseToJsonElement(settingsJson) as? JsonObject ?: return settingsJson
        val migrated = root.toMutableMap()
        migrated["mcpServers"]?.let { migrated["mcpServers"] = migrateMcpServers(it) }
        migrated["assistants"]?.let { assistants ->
            var next = migrateAssistants(assistants)
            val (quickMessageAssistants, extracted) = migrateQuickMessages(next)
            next = quickMessageAssistants
            migrated["assistants"] = migrateConversationInjections(next)
            if (extracted.isNotEmpty()) {
                val existing = (migrated["quickMessages"] as? JsonArray) ?: JsonArray(emptyList())
                val existingIds = existing.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull }.toSet()
                migrated["quickMessages"] = JsonArray(existing + extracted.filter { message ->
                    val id = (message as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                    id != null && id !in existingIds
                })
            }
        }
        (migrated["providers"] as? JsonArray)?.let { providers ->
            migrated["providers"] = JsonArray(providers.map(::migrateProvider))
        }
        Json.encodeToString(JsonObject.serializer(), JsonObject(migrated))
    }.getOrDefault(settingsJson)

    /** Keeps the decoder's key index in sync with the migrated JSON document. */
    fun migrate(document: AndroidBackupSettingsDocument): AndroidBackupSettingsDocument {
        val migrated = migrate(document.rawJson)
        return when (val decoded = AndroidBackupSettingsJsonDecoder.decode(migrated.encodeToByteArray())) {
            is AndroidBackupSettingsDecodeResult.Valid -> decoded.document
            is AndroidBackupSettingsDecodeResult.Invalid -> document
        }
    }

    private fun migrateMcpServers(element: JsonElement): JsonElement {
        val array = element as? JsonArray ?: return element
        return JsonArray(array.map { value ->
            val server = value as? JsonObject ?: return@map value
            val type = server.string("type")
            val mapped = when (type) {
                "me.rerere.rikkahub.data.mcp.McpServerConfig.SseTransportServer" -> "sse"
                "me.rerere.rikkahub.data.mcp.McpServerConfig.StreamableHTTPServer" -> "streamable_http"
                else -> return@map value
            }
            JsonObject(server + ("type" to JsonPrimitive(mapped)))
        })
    }

    private fun migrateAssistants(element: JsonElement): JsonElement {
        val assistants = element as? JsonArray ?: return element
        return JsonArray(assistants.map { value ->
            val assistant = value as? JsonObject ?: return@map value
            val presetMessages = assistant["presetMessages"] as? JsonArray ?: return@map value
            val migratedMessages = JsonArray(presetMessages.map { messageValue ->
                val message = messageValue as? JsonObject ?: return@map messageValue
                val parts = message["parts"] as? JsonArray ?: return@map messageValue
                val migratedParts = migrateParts(parts)
                if (migratedParts == parts) messageValue else JsonObject(message + ("parts" to migratedParts))
            })
            if (migratedMessages == presetMessages) value else JsonObject(assistant + ("presetMessages" to migratedMessages))
        })
    }

    private fun migrateParts(parts: JsonArray): JsonArray = JsonArray(parts.map { value ->
        val part = value as? JsonObject ?: return@map value
        val type = part["type"]?.jsonPrimitiveOrNull()?.contentOrNull
        val mappedType = type?.let { partTypeMapping[it] } ?: type
        val migrated = if (mappedType != null && mappedType != type) JsonObject(part + ("type" to JsonPrimitive(mappedType))) else part
        val output = migrated["output"] as? JsonArray ?: return@map if (migrated == part) value else migrated
        val mappedOutput = migrateParts(output)
        if (mappedOutput == output) migrated else JsonObject(migrated + ("output" to mappedOutput))
    })

    private fun migrateQuickMessages(element: JsonElement): Pair<JsonElement, JsonArray> {
        val assistants = element as? JsonArray ?: return element to JsonArray(emptyList())
        val extracted = mutableListOf<JsonElement>()
        val migrated = JsonArray(assistants.map { value ->
            val assistant = value as? JsonObject ?: return@map value
            val oldMessages = assistant["quickMessages"] as? JsonArray ?: return@map value
            val withIds = oldMessages.map { messageValue ->
                val message = messageValue as? JsonObject ?: return@map messageValue
                JsonObject(message + ("id" to JsonPrimitive(Uuid.random().toString())))
            }
            extracted.addAll(withIds)
            val ids = JsonArray(withIds.mapNotNull { (it as? JsonObject)?.get("id") })
            JsonObject(assistant - "quickMessages" + ("quickMessageIds" to ids))
        })
        return migrated to JsonArray(extracted)
    }

    private fun migrateConversationInjections(element: JsonElement): JsonElement {
        val assistants = element as? JsonArray ?: return element
        return JsonArray(assistants.map { value ->
            val assistant = value as? JsonObject ?: return@map value
            if ("allowConversationPromptInjection" !in assistant) return@map value
            val enabled = assistant["allowConversationPromptInjection"]?.jsonPrimitiveOrNull()?.booleanOrNull == true
            val updated = assistant.toMutableMap().apply {
                remove("allowConversationPromptInjection")
                if (enabled) {
                    put("modeInjectionIds", JsonArray(emptyList()))
                    put("lorebookIds", JsonArray(emptyList()))
                }
            }
            JsonObject(updated)
        })
    }

    private fun migrateProvider(provider: JsonElement): JsonElement {
        val source = provider as? JsonObject ?: return provider
        val migrated = source.toMutableMap()
        val legacy = migrated.remove("balanceOption") as? JsonObject
        if (legacy != null && source.string("type") == "openai" && "quotaQuery" !in source) {
            migrated["quotaQuery"] = legacy.toQuotaQuery()
        }
        (source["models"] as? JsonArray)?.let { models ->
            migrated["models"] = JsonArray(models.map { modelValue ->
                val model = modelValue as? JsonObject ?: return@map modelValue
                val override = model["providerOverwrite"] as? JsonObject ?: return@map modelValue
                JsonObject(model + ("providerOverwrite" to migrateProvider(override)))
            })
        }
        return JsonObject(migrated)
    }

    private fun JsonObject.toQuotaQuery(): JsonObject {
        val apiPath = this["apiPath"]?.jsonPrimitiveOrNull()?.contentOrNull ?: "/credits"
        return buildJsonObject {
            put("enabled", this@toQuotaQuery["enabled"]?.jsonPrimitiveOrNull()?.booleanOrNull ?: false)
            put("url", if (apiPath.startsWith("http")) apiPath else "{{baseUrl}}$apiPath")
            putJsonArray("headers") {
                addJsonObject {
                    put("name", "Authorization")
                    put("value", "Bearer {{apiKey}}")
                }
            }
            put("resultPath", this@toQuotaQuery["resultPath"]?.jsonPrimitiveOrNull()?.contentOrNull ?: "data.total_usage")
        }
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitiveOrNull()?.contentOrNull

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
}
