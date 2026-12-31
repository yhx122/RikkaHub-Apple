package me.rerere.rikkahub.shared.core.memory

import me.rerere.rikkahub.shared.core.security.oauth.Sha256

/** One Markdown document in an assistant's or the global memory store. */
data class MemoryFile(
    val path: String,
    val content: String,
    val updatedAt: Long,
) {
    val version: String by lazy { Sha256.digest(content.encodeToByteArray()).take(6).joinToString("") { it.toUByte().toString(16).padStart(2, '0') } }
    private val frontmatter by lazy { parseMemoryFrontmatter(content) }

    val description: String get() = frontmatter.values["description"]?.trim().orEmpty()
    val aliases: List<String> get() = frontmatter.aliases
    val body: String get() = extractMemoryBody(content)
    val displayBody: String get() = body.replace(STATED_MARKER_REGEX, "$1")
    val editableBody: String get() = if (!frontmatter.valid || !frontmatter.hasEntries) content else body
    val directory: String get() = path.substringBeforeLast('/').ifEmpty { "/" }
    val name: String get() = path.substringAfterLast('/').removeSuffix(".md")
    val title: String get() = frontmatter.values["title"]?.trim()?.ifEmpty { null } ?: memoryTitleOf(name)

    /** Rebuilds editable metadata while retaining non-editor frontmatter lines. */
    fun contentWith(title: String, description: String, aliases: List<String>, body: String): String = buildString {
        append("---\n")
        append("name: ").append(name.toYamlScalar()).append('\n')
        title.toSingleLine().takeIf(String::isNotEmpty)?.let { append("title: ").append(it.toYamlScalar()).append('\n') }
        description.toSingleLine().takeIf(String::isNotEmpty)?.let { append("description: ").append(it.toYamlScalar()).append('\n') }
        aliases.map(String::trim).filter(String::isNotEmpty).takeIf { it.isNotEmpty() }?.let { values ->
            append("aliases: [")
            append(values.joinToString(", ") { it.toYamlScalar() })
            append("]\n")
        }
        frontmatter.extraLines.forEach { append(it).append('\n') }
        append("---\n")
        body.trimStart('\r', '\n').trimEnd().takeIf(String::isNotEmpty)?.let { append('\n').append(it).append('\n') }
    }

    companion object {
        const val PROFILE_PATH = "/profile.md"
        const val PREFERENCES_PATH = "/preferences.md"
        const val MAX_BYTES = 48 * 1024
        private const val MAX_PATH_LENGTH = 128

        /** Normalizes model/user paths and rejects traversal, hidden segments, controls, and non-Markdown files. */
        fun normalizePath(raw: String): String? {
            val path = raw.trim().let { if (it.startsWith('/')) it else "/$it" }
            if (path.length > MAX_PATH_LENGTH || !path.endsWith(".md")) return null
            if (path.any { it.code < 32 || it.code in 127..159 || it == '\\' }) return null
            val segments = path.removePrefix("/").split('/')
            if (segments.any { it.isBlank() || it != it.trim() || it.startsWith('.') }) return null
            return path
        }
    }
}

private data class MemoryFrontmatter(
    val valid: Boolean,
    val hasEntries: Boolean,
    val values: Map<String, String>,
    val aliases: List<String>,
    val extraLines: List<String>,
)

private fun parseMemoryFrontmatter(content: String): MemoryFrontmatter {
    val lines = content.split('\n').map { it.removeSuffix("\r") }
    if (lines.firstOrNull() != "---") return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
    val end = (1 until lines.size).firstOrNull { lines[it] == "---" }
        ?: return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
    val values = linkedMapOf<String, String>()
    val keys = mutableSetOf<String>()
    var aliases = emptyList<String>()
    var hasEntries = false
    val extras = mutableListOf<String>()
    var index = 1
    while (index < end) {
        val line = lines[index]
        if (line.isBlank() || line.trimStart().startsWith('#')) {
            if (line.trimStart().startsWith('#')) extras += line
            index++
            continue
        }
        if (line.firstOrNull()?.isWhitespace() == true) return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
        val separator = line.indexOf(':')
        if (separator <= 0) return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
        val key = line.substring(0, separator).trim()
        if (!key.matches(Regex("[A-Za-z0-9_-]+")) || !keys.add(key)) {
            return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
        }
        hasEntries = true
        val raw = line.substring(separator + 1).trim()
        when (key) {
            "name", "title", "description" -> {
                val marker = raw.substringBefore(" #").trim()
                if (marker in setOf(">", ">-", ">+", "|", "|-", "|+")) {
                    val block = mutableListOf<String>()
                    var cursor = index + 1
                    while (cursor < end) {
                        val blockLine = lines[cursor]
                        if (blockLine.isBlank()) {
                            block += ""
                            cursor++
                            continue
                        }
                        val indent = blockLine.takeWhile { it == ' ' || it == '\t' }.length
                        if (indent == 0) break
                        block += blockLine.drop(indent)
                        cursor++
                    }
                    val literal = block.joinToString("\n")
                    values[key] = if (marker.startsWith('>')) foldMemoryBlock(literal) else literal.trim()
                    index = cursor
                } else {
                    values[key] = parseMemoryScalar(raw) ?: return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
                    index++
                }
            }
            "aliases" -> {
                values[key] = raw
                val flow = parseFlowAliases(raw)
                if (flow != null) {
                    aliases = flow
                    index++
                } else if (raw.isEmpty()) {
                    val list = mutableListOf<String>()
                    var cursor = index + 1
                    while (cursor < end && lines[cursor].trimStart().startsWith("- ")) {
                        list += parseMemoryScalar(lines[cursor].trimStart().removePrefix("- ").trim())
                            ?: return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
                        cursor++
                    }
                    aliases = list
                    index = cursor
                } else return MemoryFrontmatter(false, false, emptyMap(), emptyList(), emptyList())
            }
            else -> {
                extras += line
                index++
                while (index < end && (lines[index].firstOrNull()?.isWhitespace() == true || lines[index].trimStart().startsWith("- "))) {
                    extras += lines[index++]
                }
            }
        }
    }
    return MemoryFrontmatter(true, hasEntries, values, aliases, extras)
}

private fun parseFlowAliases(raw: String): List<String>? {
    if (!raw.startsWith('[') || !raw.endsWith(']')) return null
    val inner = raw.substring(1, raw.length - 1).trim()
    if (inner.isEmpty()) return emptyList()
    val values = mutableListOf<String>()
    var start = 0
    var quote: Char? = null
    var escaped = false
    inner.forEachIndexed { index, character ->
        if (escaped) {
            escaped = false
            return@forEachIndexed
        }
        if (quote == '"' && character == '\\') {
            escaped = true
            return@forEachIndexed
        }
        if (quote != null) {
            if (character == quote) quote = null
        } else if (character == '\'' || character == '"') {
            quote = character
        } else if (character == ',') {
            values += parseMemoryScalar(inner.substring(start, index).trim()) ?: return null
            start = index + 1
        }
    }
    if (quote != null || escaped) return null
    values += parseMemoryScalar(inner.substring(start).trim()) ?: return null
    return values
}

private fun foldMemoryBlock(literal: String): String = buildString {
    val lines = literal.split('\n')
    lines.forEachIndexed { index, line ->
        if (index > 0) append(if (line.isEmpty() || lines[index - 1].isEmpty()) '\n' else ' ')
        append(line)
    }
}.trim()

private fun parseMemoryScalar(raw: String): String? {
    if (raw.isEmpty()) return ""
    if (raw.startsWith('\'')) {
        if (raw.length < 2 || !raw.endsWith('\'')) return null
        return raw.substring(1, raw.length - 1).replace("''", "'")
    }
    if (raw.startsWith('"')) {
        if (raw.length < 2 || !raw.endsWith('"')) return null
        val inner = raw.substring(1, raw.length - 1)
        val out = StringBuilder()
        var index = 0
        while (index < inner.length) {
            val char = inner[index++]
            if (char != '\\') out.append(char) else {
                if (index >= inner.length) return null
                out.append(when (val escaped = inner[index++]) {
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    '"' -> '"'
                    '\\' -> '\\'
                    else -> return null
                })
            }
        }
        return out.toString()
    }
    return raw.substringBefore(" #").trim()
}

private fun extractMemoryBody(content: String): String {
    val lines = content.split('\n')
    if (lines.firstOrNull()?.removeSuffix("\r") != "---") return content
    val end = (1 until lines.size).firstOrNull { lines[it].removeSuffix("\r") == "---" } ?: return content
    return lines.drop(end + 1).joinToString("\n").trimStart('\r', '\n')
}

private val STATED_MARKER_REGEX = Regex("""(?m)^(\s*[-*+]\s+)\[stated]\s*""", RegexOption.IGNORE_CASE)
private fun String.toSingleLine(): String = replace(Regex("\\s+"), " ").trim()

private fun String.toYamlScalar(): String = buildString {
    append('"')
    this@toYamlScalar.forEach { char ->
        append(
            when (char) {
                '\\' -> "\\\\"
                '"' -> "\\\""
                '\n' -> "\\n"
                '\r' -> "\\r"
                '\t' -> "\\t"
                else -> char.toString()
            },
        )
    }
    append('"')
}

private val PINNED_PATH_ORDER = listOf(MemoryFile.PROFILE_PATH, MemoryFile.PREFERENCES_PATH)
private val DIRECTORY_ORDER = listOf("/", "/topics", "/areas", "/people")
private fun <T> List<T>.orderOf(item: T): Int = indexOf(item).let { if (it < 0) size else it }

fun memoryTitleOf(name: String): String = name.split('-', '_', ' ')
    .filter(String::isNotEmpty)
    .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }

fun List<MemoryFile>.groupByDirectory(): List<Pair<String, List<MemoryFile>>> =
    sortedWith(compareBy({ PINNED_PATH_ORDER.orderOf(it.path) }, { it.path }))
        .groupBy(MemoryFile::directory)
        .toList()
        .sortedWith(compareBy({ DIRECTORY_ORDER.orderOf(it.first) }, { it.first }))
