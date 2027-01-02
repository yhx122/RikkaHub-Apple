package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel

/** Lossless JSON boundary for upstream Assistant and ConversationConfig snapshots.
 *
 * These upstream records contain UUIDs, enums, and feature-specific payloads that are not yet
 * modeled in shared-core. Keeping the validated object intact prevents an Apple round trip from
 * dropping fields that this build does not understand.
 */
class AssistantConfigSnapshot private constructor(
    val raw: JsonObject,
    val conversationConfig: JsonObject?,
) {
    val assistant: JsonObject get() = raw.getValue("assistant").jsonObject

    fun encode(json: Json = Json): String = json.encodeToString(JsonObject.serializer(), raw)

    fun withAssistantPatch(patch: AssistantPatch): AssistantConfigSnapshot = copyObject(
        key = "assistant",
        fields = buildJsonObject {
            patch.name.writeString("name", this)
            patch.systemPrompt.writeString("systemPrompt", this)
            patch.messageTemplate.writeString("messageTemplate", this)
            patch.chatModelId.writeNullableString("chatModelId", this)
            patch.workspaceId.writeNullableString("workspaceId", this)
            patch.reasoningLevel.writeReasoningLevel("reasoningLevel", this)
            patch.temperature.writeNullableFloat("temperature", this)
            patch.topP.writeNullableFloat("topP", this)
            patch.maxTokens.writeNullableInt("maxTokens", this)
            patch.contextMessageLimit.writeInt("contextMessageLimit", this)
            patch.streamOutput.writeBoolean("streamOutput", this)
            patch.enableMemory.writeBoolean("enableMemory", this)
            patch.useGlobalMemory.writeBoolean("useGlobalMemory", this)
            patch.autoConsolidateMemory.writeBoolean("autoConsolidateMemory", this)
            patch.enableRecentChatsReference.writeBoolean("enableRecentChatsReference", this)
            patch.allowConversationSystemPrompt.writeBoolean("allowConversationSystemPrompt", this)
            patch.enableTimeReminder.writeBoolean("enableTimeReminder", this)
            patch.timeReminderIntervalMinutes.writeInt("timeReminderIntervalMinutes", this)
            patch.enableWebSearch.writeBoolean("enableWebSearch", this)
            patch.mcpServers.writeStringSet("mcpServers", this)
            patch.localTools.writeLocalTools("localTools", this, assistant["localTools"])
            patch.customHeaders.writeCustomHeaders("customHeaders", this, assistant["customHeaders"])
            patch.customBodies.writeCustomBodies("customBodies", this, assistant["customBodies"])
            patch.enabledSkills.writeStringSet("enabledSkills", this)
            patch.modeInjectionIds.writeStringSet("modeInjectionIds", this)
            patch.lorebookIds.writeStringSet("lorebookIds", this)
        },
    )

    fun withConversationConfigPatch(patch: ConversationConfigPatch): AssistantConfigSnapshot = copyObject(
        key = "conversationConfig",
        fields = buildJsonObject {
            patch.chatModelId.writeNullableString("chatModelId", this)
            patch.reasoningLevel.writeReasoningLevel("reasoningLevel", this)
            patch.enableWebSearch.writeBoolean("enableWebSearch", this)
            patch.builtInSearch.writeBoolean("builtInSearch", this)
            patch.mcpServers.writeStringSet("mcpServers", this)
            patch.workspaceId.writeNullableString("workspaceId", this)
            patch.enabledSkills.writeStringSet("enabledSkills", this)
            patch.modeInjectionIds.writeStringSet("modeInjectionIds", this)
            patch.lorebookIds.writeStringSet("lorebookIds", this)
        },
    )

    private fun copyObject(key: String, fields: JsonObject): AssistantConfigSnapshot {
        val previous = raw[key]?.takeUnless { it is JsonNull }?.jsonObject ?: JsonObject(emptyMap())
        val updated = JsonObject(previous + fields)
        val next = JsonObject(raw + (key to updated))
        return AssistantConfigSnapshot(next, if (key == "conversationConfig") updated else conversationConfig)
    }

    companion object {
        fun decode(source: String, json: Json = Json): AssistantConfigSnapshot {
            val root = json.parseToJsonElement(source).jsonObject
            val assistant = root["assistant"]?.jsonObject ?: error("Assistant snapshot is missing its assistant object")
            val config = root["conversationConfig"]?.takeUnless { it is JsonNull }?.jsonObject
            return AssistantConfigSnapshot(root, config)
        }
    }
}

sealed interface PatchField<out T> {
    data object Unchanged : PatchField<Nothing>
    data class Set<T>(val value: T) : PatchField<T>
}

data class AssistantPatch(
    val name: PatchField<String> = PatchField.Unchanged,
    val systemPrompt: PatchField<String> = PatchField.Unchanged,
    val messageTemplate: PatchField<String> = PatchField.Unchanged,
    val chatModelId: PatchField<String?> = PatchField.Unchanged,
    val workspaceId: PatchField<String?> = PatchField.Unchanged,
    val reasoningLevel: PatchField<ReasoningLevel> = PatchField.Unchanged,
    val temperature: PatchField<Float?> = PatchField.Unchanged,
    val topP: PatchField<Float?> = PatchField.Unchanged,
    val maxTokens: PatchField<Int?> = PatchField.Unchanged,
    val contextMessageLimit: PatchField<Int> = PatchField.Unchanged,
    val streamOutput: PatchField<Boolean> = PatchField.Unchanged,
    val enableMemory: PatchField<Boolean> = PatchField.Unchanged,
    val useGlobalMemory: PatchField<Boolean> = PatchField.Unchanged,
    val autoConsolidateMemory: PatchField<Boolean> = PatchField.Unchanged,
    val enableRecentChatsReference: PatchField<Boolean> = PatchField.Unchanged,
    val allowConversationSystemPrompt: PatchField<Boolean> = PatchField.Unchanged,
    val enableTimeReminder: PatchField<Boolean> = PatchField.Unchanged,
    val timeReminderIntervalMinutes: PatchField<Int> = PatchField.Unchanged,
    val enableWebSearch: PatchField<Boolean> = PatchField.Unchanged,
    val mcpServers: PatchField<Set<String>> = PatchField.Unchanged,
    val localTools: PatchField<Set<String>> = PatchField.Unchanged,
    val customHeaders: PatchField<List<AssistantCustomHeader>> = PatchField.Unchanged,
    val customBodies: PatchField<List<AssistantCustomBody>> = PatchField.Unchanged,
    val enabledSkills: PatchField<Set<String>> = PatchField.Unchanged,
    val modeInjectionIds: PatchField<Set<String>> = PatchField.Unchanged,
    val lorebookIds: PatchField<Set<String>> = PatchField.Unchanged,
)

data class AssistantCustomHeader(val name: String, val value: String)
data class AssistantCustomBody(val key: String, val value: JsonElement)

data class ConversationConfigPatch(
    val chatModelId: PatchField<String?> = PatchField.Unchanged,
    val reasoningLevel: PatchField<ReasoningLevel> = PatchField.Unchanged,
    val enableWebSearch: PatchField<Boolean> = PatchField.Unchanged,
    val builtInSearch: PatchField<Boolean> = PatchField.Unchanged,
    val mcpServers: PatchField<Set<String>> = PatchField.Unchanged,
    val workspaceId: PatchField<String?> = PatchField.Unchanged,
    val enabledSkills: PatchField<Set<String>> = PatchField.Unchanged,
    val modeInjectionIds: PatchField<Set<String>> = PatchField.Unchanged,
    val lorebookIds: PatchField<Set<String>> = PatchField.Unchanged,
)

private fun PatchField<String>.writeString(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, JsonPrimitive(value))
}

private fun PatchField<ReasoningLevel>.writeReasoningLevel(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, JsonPrimitive(value.name.lowercase()))
}

private fun PatchField<Boolean>.writeBoolean(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, JsonPrimitive(value))
}

private fun PatchField<Int>.writeInt(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, JsonPrimitive(value))
}

private fun PatchField<Int?>.writeNullableInt(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun PatchField<Float?>.writeNullableFloat(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun PatchField<String?>.writeNullableString(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun PatchField<Set<String>>.writeStringSet(key: String, target: kotlinx.serialization.json.JsonObjectBuilder) {
    if (this is PatchField.Set) target.put(key, buildJsonArray { value.forEach { add(JsonPrimitive(it)) } })
}

/** Keep Android sealed-option wire names and retain unknown option records during edits. */
private fun PatchField<Set<String>>.writeLocalTools(
    key: String,
    target: kotlinx.serialization.json.JsonObjectBuilder,
    previousValue: JsonElement?,
) {
    if (this !is PatchField.Set) return
    val knownWireNames = setOf(
        "javascript_engine", "time_info", "clipboard", "tts", "ask_user", "screen_time",
        "calendar", "chart_display", "phone_use",
    )
    val previous = (previousValue as? JsonArray).orEmpty()
    val unknown = previous.filter { option ->
        val wireName = (option as? JsonObject)?.get("type")?.let { it as? JsonPrimitive }?.contentOrNull
        wireName == null || wireName !in knownWireNames
    }
    target.put(key, buildJsonArray {
        unknown.forEach(::add)
        value.forEach { wireName ->
            if (wireName in knownWireNames) add(buildJsonObject { put("type", wireName) })
        }
    })
}

private fun PatchField<List<AssistantCustomHeader>>.writeCustomHeaders(
    key: String,
    target: kotlinx.serialization.json.JsonObjectBuilder,
    previousValue: kotlinx.serialization.json.JsonElement?,
) {
    val previousByName = (previousValue as? JsonArray).orEmpty().mapNotNull { value ->
        val header = value as? JsonObject ?: return@mapNotNull null
        val name = (header["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        name to header
    }.toMap()
    if (this is PatchField.Set) target.put(key, buildJsonArray {
        value.forEach { header ->
            val fields = buildJsonObject {
                put("name", header.name)
                put("value", header.value)
            }
            add(JsonObject((previousByName[header.name] ?: JsonObject(emptyMap())) + fields))
        }
    })
}

private fun PatchField<List<AssistantCustomBody>>.writeCustomBodies(
    key: String,
    target: kotlinx.serialization.json.JsonObjectBuilder,
    previousValue: kotlinx.serialization.json.JsonElement?,
) {
    if (this !is PatchField.Set) return
    val previousByKey = (previousValue as? JsonArray).orEmpty().mapNotNull { value ->
        val body = value as? JsonObject ?: return@mapNotNull null
        val bodyKey = (body["key"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        bodyKey to body
    }.toMap()
    target.put(key, buildJsonArray {
        value.forEach { body ->
            val fields = buildJsonObject {
                put("key", body.key)
                put("value", body.value)
            }
            add(JsonObject((previousByKey[body.key] ?: JsonObject(emptyMap())) + fields))
        }
    })
}
