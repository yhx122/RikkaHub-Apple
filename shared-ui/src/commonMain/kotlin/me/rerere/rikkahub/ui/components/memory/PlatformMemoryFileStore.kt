package me.rerere.rikkahub.ui.components.memory

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.memory.MemoryFileStore
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile

@Composable
expect fun rememberPlatformMemoryFileStore(): MemoryFileStore

/** Stable on-disk format shared by the Android and Apple private-file adapters. */
internal object MemoryFileStoreJsonCodec {
    fun encode(files: List<StoredMemoryFile>): String = kotlinx.serialization.json.buildJsonArray {
        files.forEach { file ->
            add(kotlinx.serialization.json.buildJsonObject {
                put("assistantId", kotlinx.serialization.json.JsonPrimitive(file.assistantId))
                put("path", kotlinx.serialization.json.JsonPrimitive(file.path))
                put("content", kotlinx.serialization.json.JsonPrimitive(file.content))
                put("updatedAt", kotlinx.serialization.json.JsonPrimitive(file.updatedAt))
            })
        }
    }.toString()

    fun decode(serialized: String): List<StoredMemoryFile> =
        kotlinx.serialization.json.Json.parseToJsonElement(serialized)
            .let { it as? kotlinx.serialization.json.JsonArray ?: error("Memory catalog must be an array") }
            .map { item ->
                val value = item as? kotlinx.serialization.json.JsonObject ?: error("Invalid memory file record")
                fun string(key: String): String =
                    (value[key] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.takeIf { it.isString }?.content ?: error("Missing memory file $key")
                val updatedAt = (value["updatedAt"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toLongOrNull() ?: error("Invalid memory file timestamp")
                StoredMemoryFile(
                    assistantId = string("assistantId"),
                    path = string("path"),
                    content = string("content"),
                    updatedAt = updatedAt,
                )
            }
}
