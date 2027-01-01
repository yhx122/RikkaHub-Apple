package me.rerere.rikkahub.ui.components.skills

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.skills.SkillStore

@Composable
expect fun rememberPlatformSkillStore(): SkillStore

/** Stable JSON envelope shared by platform-private skill stores. */
internal object SkillStoreJsonCodec {
    fun encode(skills: List<me.rerere.rikkahub.shared.core.skills.StoredSkill>): String =
        kotlinx.serialization.json.buildJsonArray {
            skills.forEach { skill ->
                add(kotlinx.serialization.json.buildJsonObject {
                    put("content", kotlinx.serialization.json.JsonPrimitive(skill.content))
                    put("enabled", kotlinx.serialization.json.JsonPrimitive(skill.enabled))
                    put("resources", kotlinx.serialization.json.buildJsonObject {
                        skill.resources.entries.sortedBy { it.key }.forEach { entry ->
                            put(entry.key, kotlinx.serialization.json.JsonPrimitive(entry.value))
                        }
                    })
                })
            }
        }.toString()

    fun decode(serialized: String): List<me.rerere.rikkahub.shared.core.skills.StoredSkill> =
        kotlinx.serialization.json.Json.parseToJsonElement(serialized)
            .let { it as? kotlinx.serialization.json.JsonArray ?: error("Skills catalog must be an array") }
            .map { item ->
                val objectValue = item as? kotlinx.serialization.json.JsonObject ?: error("Invalid skill record")
                val content = objectValue["content"] as? kotlinx.serialization.json.JsonPrimitive
                    ?: error("Missing skill content")
                val enabled = objectValue["enabled"] as? kotlinx.serialization.json.JsonPrimitive
                    ?: error("Missing skill state")
                require(content.isString && (enabled.content == "true" || enabled.content == "false"))
                val resources = objectValue["resources"]?.let { resourceElement ->
                    val resourceObject = resourceElement as? kotlinx.serialization.json.JsonObject
                        ?: error("Invalid skill resources")
                    resourceObject.mapValues { (_, resource) ->
                        val value = resource as? kotlinx.serialization.json.JsonPrimitive ?: error("Invalid skill resource")
                        require(value.isString)
                        value.content
                    }
                }.orEmpty()
                me.rerere.rikkahub.shared.core.skills.StoredSkill(content.content, enabled.content == "true", resources)
            }
}
