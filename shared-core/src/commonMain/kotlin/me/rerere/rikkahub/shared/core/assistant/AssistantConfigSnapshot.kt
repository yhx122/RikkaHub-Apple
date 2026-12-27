package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject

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

    companion object {
        fun decode(source: String, json: Json = Json): AssistantConfigSnapshot {
            val root = json.parseToJsonElement(source).jsonObject
            val assistant = root["assistant"]?.jsonObject ?: error("Assistant snapshot is missing its assistant object")
            val config = root["conversationConfig"]?.takeUnless { it is JsonNull }?.jsonObject
            return AssistantConfigSnapshot(root, config)
        }
    }
}
