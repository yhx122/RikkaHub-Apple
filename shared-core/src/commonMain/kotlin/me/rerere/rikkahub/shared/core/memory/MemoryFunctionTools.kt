package me.rerere.rikkahub.shared.core.memory

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import me.rerere.rikkahub.shared.core.tools.RegisteredFunctionTool

object MemoryFunctionToolNames {
    const val READ = "memory_read"
    const val WRITE = "memory_write"
    const val STR_REPLACE = "memory_str_replace"
    const val APPEND = "memory_append"
    const val DELETE = "memory_delete"
    const val LIST = "memory_list"

    val WRITES = setOf(WRITE, STR_REPLACE, APPEND, DELETE)
}

private const val MAX_READ_PATHS = 20
private const val IF_VERSION_DESCRIPTION = "The version returned by the most recent read or write of this file"

/** Memory tools bound to one assistant's memory id. Writes preserve repository version checks. */
fun buildMemoryFunctionTools(repository: MemoryRepository, assistantId: String): List<RegisteredFunctionTool> = listOf(
    RegisteredFunctionTool(
        definition = toolDefinition(
            MemoryFunctionToolNames.READ,
            "Read one or more memory files. Returns each file's content and version.",
            mapOf(
                "path" to arraySchema("Paths of the files to read, e.g. [\"/topics/food.md\"]", MAX_READ_PATHS),
            ),
            listOf("path"),
        ),
    ) { args ->
        val paths = when (val path = args["path"]) {
            is JsonArray -> path.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            is JsonPrimitive -> listOfNotNull(path.contentOrNull)
            else -> emptyList()
        }.take(MAX_READ_PATHS)
        require(paths.isNotEmpty()) { "path is required" }
        val files = paths.map { path -> path to repository.getFile(assistantId, path) }
        buildJsonObject {
            put("files", buildJsonArray {
                files.mapNotNull { it.second }.forEach { file ->
                    add(buildJsonObject {
                        put("path", file.path)
                        put("version", file.version)
                        put("content", file.content)
                    })
                }
            })
            val notFound = files.filter { it.second == null }.map { it.first }
            if (notFound.isNotEmpty()) put("not_found", buildJsonArray { notFound.forEach { add(it) } })
        }
    },
    RegisteredFunctionTool(
        definition = toolDefinition(
            MemoryFunctionToolNames.WRITE,
            "Create a memory file or overwrite it entirely. content is the complete file; lines not included are removed.\n" +
                "if_version: pass \"new\" for a new file, or the version returned by the most recent read or write of an existing file.",
            mapOf(
                "path" to stringSchema("Path of the file, e.g. /topics/food.md"),
                "content" to stringSchema("The complete file content"),
                "if_version" to stringSchema("\"new\" for a new file, otherwise the file's current version"),
            ),
            listOf("path", "content", "if_version"),
        ),
    ) { args ->
        val path = args.string("path")
        val content = args.string("content")
        guarded(content) { repository.writeFile(assistantId, path, content, args.string("if_version")) }
            .toToolOutput(path)
    },
    RegisteredFunctionTool(
        definition = toolDefinition(
            MemoryFunctionToolNames.STR_REPLACE,
            "Replace the single occurrence of old_str in a memory file with new_str. An empty new_str deletes it.\n" +
                "Rejected when old_str matches zero or several places.",
            mapOf(
                "path" to stringSchema("Path of the file"),
                "old_str" to stringSchema("Text to replace; must match exactly one place"),
                "new_str" to stringSchema("Replacement text; empty to delete"),
                "if_version" to stringSchema(IF_VERSION_DESCRIPTION),
            ),
            listOf("path", "old_str", "new_str", "if_version"),
        ),
    ) { args ->
        val path = args.string("path")
        val newStr = args.string("new_str")
        guarded(newStr) {
            repository.replaceInFile(assistantId, path, args.string("old_str"), newStr, args.string("if_version"))
        }.toToolOutput(path)
    },
    RegisteredFunctionTool(
        definition = toolDefinition(
            MemoryFunctionToolNames.APPEND,
            "Append one line to the end of a memory file.",
            mapOf(
                "path" to stringSchema("Path of the file"),
                "content" to stringSchema("The line to append"),
                "if_version" to stringSchema(IF_VERSION_DESCRIPTION),
            ),
            listOf("path", "content", "if_version"),
        ),
    ) { args ->
        val path = args.string("path")
        val content = args.string("content")
        require(content.isNotBlank()) { "content must not be blank" }
        guarded(content) { repository.appendToFile(assistantId, path, content, args.string("if_version")) }
            .toToolOutput(path)
    },
    RegisteredFunctionTool(
        definition = toolDefinition(
            MemoryFunctionToolNames.DELETE,
            "Delete an entire memory file. Only use when the user explicitly asks to forget a whole topic.",
            mapOf(
                "path" to stringSchema("Path of the file"),
                "if_version" to stringSchema(IF_VERSION_DESCRIPTION),
            ),
            listOf("path", "if_version"),
        ),
    ) { args ->
        val path = args.string("path")
        repository.deleteFile(assistantId, path, args.string("if_version")).toToolOutput(path)
    },
    RegisteredFunctionTool(
        definition = toolDefinition(
            MemoryFunctionToolNames.LIST,
            "List memory files (path, size, update time), optionally filtered by path prefix.",
            mapOf("path_prefix" to stringSchema("Only list files whose path starts with this, e.g. /people/")),
            emptyList(),
        ),
    ) { args ->
        val prefix = (args["path_prefix"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val files = repository.getFiles(assistantId).filter { it.path.startsWith(prefix) }
        buildJsonObject {
            put("files", buildJsonArray {
                files.forEach { file ->
                    add(buildJsonObject {
                        put("path", file.path)
                        put("size", file.content.encodeToByteArray().size)
                        put("updated_at", file.updatedAt)
                    })
                }
            })
        }
    },
)

private fun toolDefinition(name: String, description: String, properties: Map<String, JsonObject>, required: List<String>) =
    OpenAiToolDefinition(
        name = name,
        description = description,
        parametersJson = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { properties.forEach { (key, value) -> put(key, value) } })
            put("required", buildJsonArray { required.forEach { add(it) } })
        }.toString(),
    )

private fun stringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun arraySchema(description: String, maxItems: Int) = buildJsonObject {
    put("type", "array")
    put("items", buildJsonObject { put("type", "string") })
    put("maxItems", maxItems)
    put("description", description)
}

private fun JsonObject.string(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull ?: error("$key is required")

private fun MemoryWriteResult.toToolOutput(path: String): JsonObject = buildJsonObject {
    when (this@toToolOutput) {
        is MemoryWriteResult.Success -> {
            val file = file
            put("path", file?.path ?: path)
            if (file != null) put("version", file.version) else put("deleted", true)
        }
        is MemoryWriteResult.Conflict -> putConflict(path, current)
        is MemoryWriteResult.Rejected -> put("error", reason)
    }
}

private fun JsonObjectBuilder.putConflict(path: String, current: MemoryFile?) {
    if (current == null) {
        put(
            "error",
            "$path does not exist. Create it with ${MemoryFunctionToolNames.WRITE} and " +
                "if_version=\"${MemoryRepository.NEW_FILE_VERSION}\".",
        )
        return
    }
    put(
        "error",
        "Version conflict: $path already exists or has changed since you read it. " +
            "Merge your change into current_content and retry with current_version.",
    )
    put("current_version", current.version)
    put("current_content", current.content)
}

private inline fun guarded(content: String, write: () -> MemoryWriteResult): MemoryWriteResult {
    val forbidden = findForbiddenMemoryContent(content) ?: return write()
    return MemoryWriteResult.Rejected(
        "Refused: the content looks like it contains $forbidden, which is never stored in memory. " +
            "Leave it out, and tell the user in one sentence that it cannot be saved.",
    )
}

/** Exact upstream deny rules: valid PRC identity numbers, SSNs, and Luhn-valid card numbers. */
internal fun findForbiddenMemoryContent(text: String): String? = when {
    chineseIdRegex.findAll(text).any { isValidChineseId(it.value) } -> "an ID number"
    ssnRegex.containsMatchIn(text) -> "a social security number"
    paymentCardRegex.findAll(text).any { isLuhnValid(it.value.filter(Char::isDigit)) } -> "a bank card number"
    else -> null
}

private val chineseIdRegex = Regex("""(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)""")
private val paymentCardRegex = Regex("""(?<![\d-])\d(?:[ -]?\d){14,18}(?![\d-])""")
private val ssnRegex = Regex("""(?<![\d-])(?!000|666|9\d\d)\d{3}-(?!00)\d{2}-(?!0000)\d{4}(?![\d-])""")
private val chineseIdWeights = intArrayOf(7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2)
private const val CHINESE_ID_CHECK_CHARS = "10X98765432"

private fun isValidChineseId(id: String): Boolean {
    val sum = chineseIdWeights.indices.sumOf { (id[it] - '0') * chineseIdWeights[it] }
    return CHINESE_ID_CHECK_CHARS[sum % 11] == id.last().uppercaseChar()
}

private fun isLuhnValid(digits: String): Boolean {
    var sum = 0
    digits.reversed().forEachIndexed { index, char ->
        var digit = char - '0'
        if (index % 2 == 1) {
            digit *= 2
            if (digit > 9) digit -= 9
        }
        sum += digit
    }
    return sum % 10 == 0
}
