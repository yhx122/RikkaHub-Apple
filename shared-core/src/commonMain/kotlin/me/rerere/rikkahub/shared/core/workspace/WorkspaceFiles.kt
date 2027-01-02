package me.rerere.rikkahub.shared.core.workspace

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import me.rerere.rikkahub.shared.core.tools.RegisteredFunctionTool

/** A private app-owned workspace. Platform implementations must reject symlinks at every path component. */
interface WorkspaceFileStore {
    suspend fun list(relativeDirectory: String): List<WorkspaceFileEntry>
    /** Implementations must stop reading after [maxChars] plus one character. */
    suspend fun readText(relativePath: String, maxChars: Int = WorkspaceFileTools.MAX_READ_CHARS): String
/** Atomically replaces one UTF-8 workspace file and rejects symlinked paths. */
    suspend fun writeText(relativePath: String, content: String)
}

data class WorkspaceFileEntry(val name: String, val path: String, val directory: Boolean, val sizeBytes: Long)

object WorkspaceFileTools {
    const val LIST = "workspace_list_files"
    const val READ = "workspace_read_file"
    const val WRITE = "workspace_write_file"
    const val MAX_ENTRIES = 200
    const val MAX_READ_CHARS = 32 * 1024
    const val MAX_WRITE_CHARS = 32 * 1024

    /** Paths are deliberately canonical relative paths: no roots, dot segments, or platform separators. */
    fun isSafeRelativePath(path: String): Boolean = path.isEmpty() ||
        (!path.contains('\u0000') && !path.startsWith('/') && !path.startsWith('\\') && !path.contains('\\') &&
            !path.contains(':') && path.split('/').all { it.isNotEmpty() && it != "." && it != ".." })

    fun create(store: WorkspaceFileStore, json: Json = Json): List<RegisteredFunctionTool> {
        fun schema(description: String) = json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { put("path", buildJsonObject { put("type", "string"); put("description", description) }) })
            put("required", buildJsonArray { add(JsonPrimitive("path")) })
            put("additionalProperties", false)
        })
        fun path(args: JsonObject): String? = (args["path"] as? JsonPrimitive)
            ?.takeIf { it.isString }?.content?.takeIf(::isSafeRelativePath)
        val writeSchema = json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("path", buildJsonObject { put("type", "string"); put("description", "Relative file path.") })
                put("content", buildJsonObject { put("type", "string"); put("description", "UTF-8 file contents, at most $MAX_WRITE_CHARS characters.") })
            })
            put("required", buildJsonArray { add(JsonPrimitive("path")); add(JsonPrimitive("content")) })
            put("additionalProperties", false)
        })
        return listOf(
            RegisteredFunctionTool(OpenAiToolDefinition(LIST, "List entries in the private app workspace directory.", schema("Relative directory; empty string means workspace root."))) { args ->
                val relative = path(args) ?: return@RegisteredFunctionTool error("invalid_path")
                val all = store.list(relative)
                val entries = all.take(MAX_ENTRIES).map { EntryDto(it.name, it.path, it.directory, it.sizeBytes) }
                buildJsonObject { put("entries", json.encodeToJsonElement(EntrySerializer, entries)); put("truncated", all.size > MAX_ENTRIES) }
            },
            RegisteredFunctionTool(OpenAiToolDefinition(READ, "Read a bounded UTF-8 text file from the private app workspace.", schema("Relative file path."))) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                val content = store.readText(relative, MAX_READ_CHARS)
                buildJsonObject { put("path", relative); put("content", content.take(MAX_READ_CHARS)); put("truncated", content.length > MAX_READ_CHARS) }
            },
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(WRITE, "Write a bounded UTF-8 text file in the private app workspace.", writeSchema),
                requiresApproval = { true },
            ) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                val content = (args["content"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return@RegisteredFunctionTool error("invalid_content")
                if (content.length > MAX_WRITE_CHARS) return@RegisteredFunctionTool error("content_too_large")
                store.writeText(relative, content)
                buildJsonObject { put("path", relative); put("written", true) }
            },
        )
    }

    private fun error(code: String) = buildJsonObject { put("error", code) }
}

@kotlinx.serialization.Serializable
private data class EntryDto(val name: String, val path: String, val directory: Boolean, val sizeBytes: Long)
private val EntrySerializer = kotlinx.serialization.builtins.ListSerializer(EntryDto.serializer())
