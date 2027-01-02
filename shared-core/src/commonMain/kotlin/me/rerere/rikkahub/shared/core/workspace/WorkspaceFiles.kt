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
    /** Creates a new empty UTF-8 file and fails if an entry already exists. */
    suspend fun createTextFile(relativePath: String)
    /** Creates a new workspace directory and fails if an entry already exists. */
    suspend fun createDirectory(relativePath: String)
    /** Removes one regular file. Directories and symlinked paths must be rejected. */
    suspend fun deleteTextFile(relativePath: String)
    /** Renames one regular file within its existing parent directory; destinations are never replaced. */
    suspend fun renameTextFile(relativePath: String, newName: String)
    /** Moves one regular file into an existing directory; same-directory moves are no-ops. */
    suspend fun moveTextFile(relativePath: String, targetDirectory: String)
}

data class WorkspaceFileEntry(val name: String, val path: String, val directory: Boolean, val sizeBytes: Long)
@kotlinx.serialization.Serializable
data class WorkspaceSearchMatch(val path: String, val line: Int, val snippet: String)
data class WorkspaceSearchResult(val matches: List<WorkspaceSearchMatch>, val filesScanned: Int, val truncated: Boolean)

object WorkspaceFileTools {
    const val LIST = "workspace_list_files"
    const val READ = "workspace_read_file"
    const val WRITE = "workspace_write_file"
    const val CREATE = "workspace_create_file"
    const val CREATE_DIRECTORY = "workspace_create_directory"
    const val DELETE = "workspace_delete_file"
    const val RENAME = "workspace_rename_file"
    const val MOVE = "workspace_move_file"
    const val SEARCH = "workspace_search_files"
    const val MAX_ENTRIES = 200
    const val MAX_READ_CHARS = 32 * 1024
    const val MAX_WRITE_CHARS = 32 * 1024
    const val MAX_SEARCH_FILES = 100
    private const val MAX_SEARCH_DIRECTORIES = 100
    private const val MAX_SEARCH_MATCHES = 50
    private const val MAX_SEARCH_SNIPPET_CHARS = 240

    /** Paths are deliberately canonical relative paths: no roots, dot segments, or platform separators. */
    fun isSafeRelativePath(path: String): Boolean = path.isEmpty() ||
        (!path.contains('\u0000') && !path.startsWith('/') && !path.startsWith('\\') && !path.contains('\\') &&
            !path.contains(':') && path.split('/').all { it.isNotEmpty() && it != "." && it != ".." })

    /** Validates one filename segment; nested paths are never accepted as rename targets. */
    fun isSafeFileName(name: String): Boolean = name.isNotBlank() && name != "." && name != ".." &&
        '/' !in name && '\\' !in name && isSafeRelativePath(name)

    /** Searches bounded UTF-8 files recursively for a literal, case-insensitive text match. */
    suspend fun search(store: WorkspaceFileStore, startPath: String, query: String): WorkspaceSearchResult {
        require(isSafeRelativePath(startPath)) { "Workspace search path is invalid" }
        require(query.isNotBlank() && query.length <= 256) { "Workspace search query is invalid" }

        val pendingDirectories = mutableListOf(startPath)
        val visitedDirectories = mutableSetOf<String>()
        val matches = mutableListOf<WorkspaceSearchMatch>()
        var filesScanned = 0
        var truncated = false
        while (pendingDirectories.isNotEmpty() && matches.size < MAX_SEARCH_MATCHES) {
            val directory = pendingDirectories.removeAt(0)
            if (!visitedDirectories.add(directory)) continue
            if (visitedDirectories.size > MAX_SEARCH_DIRECTORIES) {
                truncated = true
                break
            }
            val entries = store.list(directory)
            if (entries.size > MAX_ENTRIES) truncated = true
            entries.take(MAX_ENTRIES).forEach { entry ->
                if (entry.directory) {
                    if (isSafeRelativePath(entry.path) && entry.path.isNotEmpty() &&
                        visitedDirectories.size + pendingDirectories.size < MAX_SEARCH_DIRECTORIES
                    ) {
                        pendingDirectories += entry.path
                    } else {
                        truncated = true
                    }
                } else if (filesScanned < MAX_SEARCH_FILES && isSafeRelativePath(entry.path) && entry.path.isNotEmpty()) {
                    filesScanned++
                    val content = store.readText(entry.path, MAX_READ_CHARS)
                    content.lineSequence().forEachIndexed { lineIndex, line ->
                        if (line.contains(query, ignoreCase = true) && matches.size < MAX_SEARCH_MATCHES) {
                            matches += WorkspaceSearchMatch(entry.path, lineIndex + 1, line.searchSnippet(query))
                        }
                    }
                    if (content.length > MAX_READ_CHARS) truncated = true
                } else {
                    truncated = true
                }
            }
            if (matches.size >= MAX_SEARCH_MATCHES) truncated = true
            if (filesScanned >= MAX_SEARCH_FILES && pendingDirectories.isNotEmpty()) truncated = true
        }
        return WorkspaceSearchResult(matches, filesScanned, truncated)
    }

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
        val searchSchema = json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("path", buildJsonObject { put("type", "string"); put("description", "Optional relative directory to search; empty string means workspace root.") })
                put("query", buildJsonObject { put("type", "string"); put("description", "Literal text to find in UTF-8 text files, up to 256 characters.") })
            })
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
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
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(CREATE, "Create a new empty UTF-8 file in the private app workspace. Existing entries are never overwritten.", schema("Relative path for the new file; its parent directory must already exist.")),
                requiresApproval = { true },
            ) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                store.createTextFile(relative)
                buildJsonObject { put("path", relative); put("created", true) }
            },
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(CREATE_DIRECTORY, "Create a new directory in the private app workspace. Existing entries are never replaced.", schema("Relative path for the new directory; its parent directory must already exist.")),
                requiresApproval = { true },
            ) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                store.createDirectory(relative)
                buildJsonObject { put("path", relative); put("created", true) }
            },
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(DELETE, "Delete one text file from the private app workspace. Directories cannot be deleted.", schema("Relative path to one existing file.")),
                requiresApproval = { true },
            ) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                store.deleteTextFile(relative)
                buildJsonObject { put("path", relative); put("deleted", true) }
            },
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(RENAME, "Rename one text file inside its existing workspace directory. Existing files and directories are never replaced.", json.encodeToString(JsonObject.serializer(), buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("path", buildJsonObject { put("type", "string"); put("description", "Relative path to the existing file.") })
                        put("newName", buildJsonObject { put("type", "string"); put("description", "New filename in the same directory; do not include a path.") })
                    })
                    put("required", buildJsonArray { add(JsonPrimitive("path")); add(JsonPrimitive("newName")) })
                    put("additionalProperties", false)
                })),
                requiresApproval = { true },
            ) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                val newName = (args["newName"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?.takeIf(::isSafeFileName) ?: return@RegisteredFunctionTool error("invalid_name")
                store.renameTextFile(relative, newName)
                buildJsonObject { put("path", relative); put("newName", newName); put("renamed", true) }
            },
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(MOVE, "Move one regular workspace file into an existing directory without replacing an existing entry.", json.encodeToString(JsonObject.serializer(), buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("path", buildJsonObject { put("type", "string"); put("description", "Relative path to the existing file.") })
                        put("targetDirectory", buildJsonObject { put("type", "string"); put("description", "Existing relative workspace directory; empty means workspace root.") })
                    })
                    put("required", buildJsonArray { add(JsonPrimitive("path")); add(JsonPrimitive("targetDirectory")) })
                    put("additionalProperties", false)
                })),
                requiresApproval = { true },
            ) { args ->
                val relative = path(args)?.takeIf(String::isNotEmpty) ?: return@RegisteredFunctionTool error("invalid_path")
                val target = (args["targetDirectory"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?.takeIf(::isSafeRelativePath) ?: return@RegisteredFunctionTool error("invalid_directory")
                store.moveTextFile(relative, target)
                buildJsonObject { put("path", relative); put("targetDirectory", target); put("moved", true) }
            },
            RegisteredFunctionTool(OpenAiToolDefinition(SEARCH, "Find literal text in a bounded number of UTF-8 workspace files and return short matching lines.", searchSchema)) { args ->
                val start = (args["path"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
                if (!isSafeRelativePath(start)) return@RegisteredFunctionTool error("invalid_path")
                val query = (args["query"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?.takeIf { it.isNotBlank() && it.length <= 256 }
                    ?: return@RegisteredFunctionTool error("invalid_query")
                val result = search(store, start, query)
                buildJsonObject {
                    put("matches", json.encodeToJsonElement(WorkspaceSearchMatchSerializer, result.matches))
                    put("filesScanned", result.filesScanned)
                    put("truncated", result.truncated)
                }
            },
        )
    }

    private fun error(code: String) = buildJsonObject { put("error", code) }

    private fun String.searchSnippet(query: String): String {
        if (length <= MAX_SEARCH_SNIPPET_CHARS) return this
        val matchStart = indexOf(query, ignoreCase = true).coerceAtLeast(0)
        val start = (matchStart - MAX_SEARCH_SNIPPET_CHARS / 3).coerceAtLeast(0)
        val end = (start + MAX_SEARCH_SNIPPET_CHARS).coerceAtMost(length)
        return (if (start > 0) "…" else "") + substring(start, end) + if (end < length) "…" else ""
    }
}

@kotlinx.serialization.Serializable
private data class EntryDto(val name: String, val path: String, val directory: Boolean, val sizeBytes: Long)
private val EntrySerializer = kotlinx.serialization.builtins.ListSerializer(EntryDto.serializer())

@kotlinx.serialization.Serializable
private val WorkspaceSearchMatchSerializer = kotlinx.serialization.builtins.ListSerializer(WorkspaceSearchMatch.serializer())
