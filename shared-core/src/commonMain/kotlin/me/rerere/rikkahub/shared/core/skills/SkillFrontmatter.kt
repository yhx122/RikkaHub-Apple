package me.rerere.rikkahub.shared.core.skills

/** Metadata currently consumed by Android's SkillManager from a skill's SKILL.md. */
data class SkillFrontmatter(
    val name: String,
    val description: String,
    val compatibility: String? = null,
    /** Other top-level string fields are retained without assigning execution semantics. */
    val extraFields: Map<String, String> = emptyMap(),
)

sealed interface SkillFrontmatterParseResult {
    data class Valid(val fields: Map<String, String>) : SkillFrontmatterParseResult
    data object MissingOrMalformed : SkillFrontmatterParseResult
}

/** Parses the scalar YAML frontmatter forms used by Android Skills, including folded descriptions. */
object SkillFrontmatterParser {
    fun parse(content: String): SkillFrontmatterParseResult {
        val lines = content.split('\n').map { it.removeSuffix("\r") }
        if (lines.firstOrNull() != "---") return SkillFrontmatterParseResult.Valid(emptyMap())
        val end = (1 until lines.size).firstOrNull { lines[it] == "---" }
            ?: return SkillFrontmatterParseResult.MissingOrMalformed

        val values = linkedMapOf<String, String>()
        var index = 1
        var acceptsNestedValue = false
        while (index < end) {
            val line = lines[index]
            if (line.isBlank() || line.trimStart().startsWith('#')) {
                index++
                continue
            }
            if (line.firstOrNull()?.isWhitespace() == true) {
                // Android's SafeConstructor accepts nested optional metadata maps and lists.
                // They do not affect SkillManager's indexed fields, but rejecting them here
                // made otherwise valid imported Agent Skills impossible to install.
                if (!acceptsNestedValue) return SkillFrontmatterParseResult.MissingOrMalformed
                index++
                continue
            }
            acceptsNestedValue = false
            val separator = line.indexOf(':')
            if (separator <= 0) return SkillFrontmatterParseResult.MissingOrMalformed
            val key = line.substring(0, separator).trim()
            if (!key.matches(Regex("[A-Za-z0-9_-]+")) || key in values) {
                return SkillFrontmatterParseResult.MissingOrMalformed
            }
            val rawValue = line.substring(separator + 1).trimStart()
            if (rawValue.isBlank()) {
                // A blank YAML value may introduce a nested map/list (such as `metadata:`).
                // Ignore its subtree, as the Android SkillManager only consumes top-level
                // name, description, and compatibility strings.
                acceptsNestedValue = true
                index++
                continue
            }
            val blockMarker = rawValue.substringBefore(" #").trim()
            if (blockMarker == ">" || blockMarker == ">-" || blockMarker == ">+" ||
                blockMarker == "|" || blockMarker == "|-" || blockMarker == "|+"
            ) {
                val block = mutableListOf<String>()
                index++
                while (index < end) {
                    val blockLine = lines[index]
                    if (blockLine.isBlank()) {
                        block += ""
                        index++
                        continue
                    }
                    val indent = blockLine.takeWhile { it == ' ' || it == '\t' }.length
                    if (indent == 0) break
                    block += blockLine.drop(indent)
                    index++
                }
                val literal = block.joinToString("\n")
                values[key] = if (blockMarker.startsWith('>')) foldBlock(literal) else literal.trim()
                continue
            }
            when (val scalar = parseScalar(rawValue)) {
                ScalarResult.NotString -> Unit
                ScalarResult.Malformed -> return SkillFrontmatterParseResult.MissingOrMalformed
                is ScalarResult.StringValue -> values[key] = scalar.value
            }
            index++
        }
        return SkillFrontmatterParseResult.Valid(values)
    }

    private sealed interface ScalarResult {
        data class StringValue(val value: String) : ScalarResult
        data object NotString : ScalarResult
        data object Malformed : ScalarResult
    }

    private fun parseScalar(raw: String): ScalarResult {
        val value = stripInlineComment(raw).trim()
        if (value.isEmpty()) return ScalarResult.NotString
        if (value.startsWith('\'')) {
            if (value.length < 2 || !value.endsWith('\'')) return ScalarResult.Malformed
            return ScalarResult.StringValue(value.substring(1, value.length - 1).replace("''", "'"))
        }
        if (value.startsWith('"')) {
            if (value.length < 2 || !value.endsWith('"')) return ScalarResult.Malformed
            val inner = value.substring(1, value.length - 1)
            val decoded = StringBuilder()
            var index = 0
            while (index < inner.length) {
                if (inner[index] != '\\') {
                    decoded.append(inner[index++])
                    continue
                }
                if (index + 1 >= inner.length) return ScalarResult.Malformed
                decoded.append(when (val escaped = inner[index + 1]) {
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    '"' -> '"'
                    '\\' -> '\\'
                    else -> return ScalarResult.Malformed
                })
                index += 2
            }
            return ScalarResult.StringValue(decoded.toString())
        }
        if (value.first() in "[{*&!|>@`%" || value == "~" ||
            value.equals("null", true) || value.equals("true", true) || value.equals("false", true) ||
            value.matches(Regex("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?"))
        ) return ScalarResult.NotString
        return ScalarResult.StringValue(value)
    }

    private fun stripInlineComment(raw: String): String {
        var singleQuoted = false
        var doubleQuoted = false
        var escaped = false
        raw.forEachIndexed { index, character ->
            if (escaped) {
                escaped = false
                return@forEachIndexed
            }
            if (doubleQuoted && character == '\\') {
                escaped = true
                return@forEachIndexed
            }
            if (!doubleQuoted && character == '\'') {
                singleQuoted = !singleQuoted
                return@forEachIndexed
            }
            if (!singleQuoted && character == '"') {
                doubleQuoted = !doubleQuoted
                return@forEachIndexed
            }
            if (!singleQuoted && !doubleQuoted && character == '#' && index > 0 && raw[index - 1].isWhitespace()) {
                return raw.substring(0, index)
            }
        }
        return raw
    }

    private fun foldBlock(literal: String): String {
        val lines = literal.split('\n')
        return buildString {
            lines.forEachIndexed { index, line ->
                if (index > 0) append(if (line.isEmpty() || lines[index - 1].isEmpty()) '\n' else ' ')
                append(line)
            }
        }.trim()
    }
}

enum class SkillValidationError {
    ContentTooLarge,
    MissingName,
    NameHasSurroundingWhitespace,
    NameTooLong,
    NameStartsWithDot,
    NameHasInvalidChars,
    MissingDescription,
    MalformedFrontmatter,
}

sealed interface SkillValidationResult {
    data class Valid(val metadata: SkillFrontmatter) : SkillValidationResult
    data class Invalid(val error: SkillValidationError) : SkillValidationResult
}

object SkillValidator {
    const val MAX_NAME_LENGTH = 64
    /** Matches the bound enforced by the Android and iOS document pickers. */
    const val MAX_CONTENT_BYTES = 1024 * 1024

    fun validate(content: String): SkillValidationResult {
        if (content.encodeToByteArray().size > MAX_CONTENT_BYTES) {
            return SkillValidationResult.Invalid(SkillValidationError.ContentTooLarge)
        }
        val fields = when (val parsed = SkillFrontmatterParser.parse(content)) {
            is SkillFrontmatterParseResult.Valid -> parsed.fields
            SkillFrontmatterParseResult.MissingOrMalformed ->
                return SkillValidationResult.Invalid(SkillValidationError.MalformedFrontmatter)
        }
        val name = fields["name"]?.takeIf(String::isNotBlank)
            ?: return SkillValidationResult.Invalid(SkillValidationError.MissingName)
        if (name != name.trim()) return SkillValidationResult.Invalid(SkillValidationError.NameHasSurroundingWhitespace)
        if (name.length > MAX_NAME_LENGTH) return SkillValidationResult.Invalid(SkillValidationError.NameTooLong)
        if (name.startsWith('.')) return SkillValidationResult.Invalid(SkillValidationError.NameStartsWithDot)
        if (name.any { it == '/' || it == '\\' || it.code < 32 || it.code in 127..159 }) {
            return SkillValidationResult.Invalid(SkillValidationError.NameHasInvalidChars)
        }
        val description = fields["description"]?.takeIf(String::isNotBlank)
            ?: return SkillValidationResult.Invalid(SkillValidationError.MissingDescription)
        return SkillValidationResult.Valid(
            SkillFrontmatter(
                name = name,
                description = description,
                compatibility = fields["compatibility"],
                extraFields = fields - setOf("name", "description", "compatibility"),
            ),
        )
    }
}
