package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel

/**
 * Captures Android Assistant defaults when a conversation is first created. A supplied config is
 * already a per-conversation snapshot and is returned unchanged on later loads or assistant edits.
 * Model-dependent built-in search is supplied by the caller because Assistant JSON stores only a
 * model reference, not the selected model's capability list.
 */
fun AssistantConfigSnapshot.initialConversationConfig(
    existing: ConversationConfig? = null,
    builtInSearchEnabled: Boolean = false,
): ConversationConfig {
    if (existing != null) return existing
    val assistant = assistant
    val legacyReasoning = assistant.boolean("reasoningEnabled")
    val reasoning = assistant.string("reasoningLevel")?.let(::reasoningLevelFromWire)
        ?: if (legacyReasoning == false) ReasoningLevel.OFF else ReasoningLevel.AUTO
    return ConversationConfig(
        assistantChatModelId = assistant.string("chatModelId"),
        temperature = assistant.string("temperature")?.toDoubleOrNull(),
        topP = assistant.string("topP")?.toDoubleOrNull(),
        maxTokens = assistant.string("maxTokens")?.toIntOrNull()?.takeIf { it > 0 },
        customBody = assistant.customBody(),
        reasoningLevel = reasoning,
        reasoningEnabled = null,
        webSearchEnabled = assistant.boolean("enableWebSearch") ?: false,
        builtInSearchEnabled = builtInSearchEnabled,
        mcpServerIds = assistant.stringSet("mcpServers"),
        workspaceId = assistant.string("workspaceId"),
        enabledSkills = assistant.stringSet("enabledSkills"),
        modeInjectionIds = assistant.stringSet("modeInjectionIds"),
        lorebookIds = assistant.stringSet("lorebookIds"),
    )
}

private fun reasoningLevelFromWire(value: String): ReasoningLevel =
    ReasoningLevel.entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: ReasoningLevel.AUTO

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.boolean(name: String): Boolean? = string(name)?.toBooleanStrictOrNull()

private fun JsonObject.stringSet(name: String): Set<String> =
    (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()

private fun JsonObject.customBody(): JsonObject {
    val values = (this["customBodies"] as? JsonArray).orEmpty().mapNotNull { entry ->
        val body = entry as? JsonObject ?: return@mapNotNull null
        val key = (body["key"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val value = body["value"] ?: return@mapNotNull null
        key to value
    }
    return values.fold(JsonObject(emptyMap())) { accumulated, (key, value) ->
        JsonObject(accumulated + (key to accumulated[key].mergeCustomBodyValue(value)))
    }
}

private fun JsonElement?.mergeCustomBodyValue(next: JsonElement): JsonElement =
    if (this is JsonObject && next is JsonObject) {
        next.entries.fold(this) { merged, (key, value) ->
            JsonObject(merged + (key to merged[key].mergeCustomBodyValue(value)))
        }
    } else next
