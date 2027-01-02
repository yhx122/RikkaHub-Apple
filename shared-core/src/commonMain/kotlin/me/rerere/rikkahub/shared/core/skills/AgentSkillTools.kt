package me.rerere.rikkahub.shared.core.skills

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import me.rerere.rikkahub.shared.core.tools.RegisteredFunctionTool

/** On-demand Agent Skills activation for the installed skills selected by one assistant. */
object AgentSkillTools {
    const val USE_SKILL = "use_skill"
    const val MAX_ACTIVATED_BODY_CHARS = 12_000
    const val MAX_PROMPT_CONTEXT_CHARS = 24_000
    private const val MAX_SKILL_RESOURCE_INDEX_CHARS = 768
    private const val MAX_SKILL_COMPATIBILITY_CHARS = 512

    /** Short metadata directory for the system prompt; full instructions are returned only on activation. */
    fun promptContext(skills: List<IndexedSkill>): String {
        val available = selectedEnabled(skills)
        if (available.isEmpty()) return ""
        return buildString {
            appendLine("Available skills are listed below. When a task matches one, call the `use_skill` tool to load its instructions before proceeding.")
            appendLine("<available_skills>")
            var remaining = MAX_PROMPT_CONTEXT_CHARS - length - "</available_skills>".length
            available.forEach { skill ->
                if (remaining <= 0) return@forEach
                val name = skill.metadata.name.take(128).escapeXml()
                val open = "  <skill>\n    <name>$name</name>\n    <description>"
                val hasResources = skill.resources.isNotEmpty()
                val hasCompatibility = !skill.metadata.compatibility.isNullOrBlank()
                val resourceOpen = if (hasResources) "\n    <resources>" else ""
                val resourceClose = if (hasResources) "</resources>" else ""
                val compatibilityOpen = if (hasCompatibility) "\n    <compatibility>" else ""
                val compatibilityClose = if (hasCompatibility) "</compatibility>" else ""
                val close = "</description>$compatibilityClose$resourceClose\n  </skill>\n"
                val resourceBudget = if (hasResources) {
                    minOf(MAX_SKILL_RESOURCE_INDEX_CHARS, (remaining - open.length - close.length - compatibilityOpen.length) / 3)
                } else {
                    0
                }
                val compatibilityBudget = if (hasCompatibility) {
                    minOf(
                        MAX_SKILL_COMPATIBILITY_CHARS,
                        (remaining - open.length - close.length - resourceOpen.length - resourceBudget - compatibilityOpen.length).coerceAtLeast(0) / 3,
                    )
                } else {
                    0
                }
                val descriptionBudget = minOf(
                    1024,
                    (remaining - open.length - close.length - resourceOpen.length - resourceBudget - compatibilityOpen.length - compatibilityBudget).coerceAtLeast(0),
                )
                if (descriptionBudget == 0) return@forEach
                // Bound the escaped representation, not the raw metadata: XML entities can
                // expand one input character to several characters (for example `&` -> `&amp;`).
                // Taking a raw prefix first could make one long description consume no space
                // at all and hide otherwise usable skills from the model.
                val description = skill.metadata.description.escapeXmlPrefix(minOf(1024, descriptionBudget))
                if (description.isEmpty()) return@forEach
                val compatibility = skill.metadata.compatibility
                    ?.takeIf { hasCompatibility }
                    ?.escapeXmlPrefix(compatibilityBudget)
                    .orEmpty()
                val resources = if (hasResources) resourceIndex(skill.resources.keys, resourceBudget) else ""
                val section = open + description + "</description>" + compatibilityOpen + compatibility + compatibilityClose +
                    resourceOpen + resources + resourceClose + "\n  </skill>\n"
                if (section.length > remaining) return@forEach
                append(section)
                remaining -= section.length
            }
            append("</available_skills>")
        }
    }

    /** Creates a single read-only activation tool. No file path or arbitrary resource access is accepted. */
    fun create(skills: List<IndexedSkill>, json: Json = Json): List<RegisteredFunctionTool> {
        val available = selectedEnabled(skills)
        if (available.isEmpty()) return emptyList()
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Exact name of an available skill")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional relative file path linked from this skill's SKILL.md. Omit to load the default instructions; do not guess paths.")
                })
                put("offset", buildJsonObject {
                    put("type", "integer")
                    put("minimum", 0)
                    put("description", "Optional character offset returned as nextOffset when a long skill document was truncated.")
                })
            })
            put("required", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("name")) })
            put("additionalProperties", false)
        }
        return listOf(
            RegisteredFunctionTool(
                definition = OpenAiToolDefinition(
                    name = USE_SKILL,
                    description = "Load the instructions for a selected Agent Skill when the user's request matches it.",
                    parametersJson = json.encodeToString(JsonObject.serializer(), schema),
                ),
            ) { arguments ->
                val name = (arguments["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return@RegisteredFunctionTool skillError("invalid_arguments")
                // The prompt publishes XML-escaped names. Accept the exact published form too,
                // because models often copy that visible name into the tool arguments.
                val skill = available.firstOrNull { it.metadata.name == name || it.metadata.name.escapeXml() == name }
                    ?: return@RegisteredFunctionTool skillError("skill_unavailable")
                val pathElement = arguments["path"]
                if (pathElement != null && pathElement !is JsonPrimitive) return@RegisteredFunctionTool skillError("invalid_arguments")
                val path = (pathElement as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (pathElement != null && path == null) return@RegisteredFunctionTool skillError("invalid_arguments")
                val offsetElement = arguments["offset"]
                val offset = if (offsetElement == null) {
                    0
                } else {
                    val primitive = offsetElement as? JsonPrimitive
                        ?: return@RegisteredFunctionTool skillError("invalid_arguments")
                    if (primitive.isString) return@RegisteredFunctionTool skillError("invalid_arguments")
                    primitive.content.toIntOrNull()?.takeIf { it >= 0 }
                        ?: return@RegisteredFunctionTool skillError("invalid_arguments")
                }
                var resolvedPath: String? = null
                val body = if (path.isNullOrBlank()) {
                    extractInstructions(skill.content)
                } else {
                    // Android resolves relative skill links against the skill directory, so
                    // the common Markdown form `./references/file.md` is equivalent to
                    // `references/file.md`. Normalize only harmless dot segments; `..`,
                    // empty segments, absolute paths and platform separators remain rejected.
                    val normalizedPath = normalizeResourcePath(path)
                        ?: return@RegisteredFunctionTool skillError("invalid_resource_path")
                    if (normalizedPath.equals("SKILL.md", ignoreCase = true)) {
                        resolvedPath = "SKILL.md"
                        skill.content
                    } else {
                        // Resource paths are XML-escaped in promptContext. Resolve a copied
                        // escaped path back to the already validated package key without decoding
                        // or interpreting it as a filesystem path.
                        val resource = skill.resources.entries.firstOrNull { (storedPath, _) ->
                            SkillPackageValidator.isSafeRelativePath(storedPath) &&
                                (storedPath == normalizedPath || storedPath.escapeXml() == normalizedPath)
                        } ?: return@RegisteredFunctionTool skillError("resource_unavailable")
                        resolvedPath = resource.key
                        resource.value
                    }
                }
                val chunk = body.chunkAt(offset)
                    ?: return@RegisteredFunctionTool skillError("invalid_offset")
                buildJsonObject {
                    put("name", skill.metadata.name)
                    resolvedPath?.let { put("path", it) }
                    put("instructions", chunk.text)
                    put("offset", offset)
                    put("truncated", chunk.nextOffset != null)
                    chunk.nextOffset?.let { put("nextOffset", it) }
                }
            },
        )
    }

    private fun skillError(code: String) = buildJsonObject { put("error", code) }

    private fun normalizeResourcePath(path: String): String? {
        if (path.startsWith('/') || '\\' in path) return null
        val normalized = path.split('/').filterNot { it == "." }.joinToString("/")
        return normalized.takeIf(SkillPackageValidator::isSafeRelativePath)
    }

    private fun selectedEnabled(skills: List<IndexedSkill>): List<IndexedSkill> = skills
        .asSequence()
        .filter(IndexedSkill::enabled)
        .distinctBy { it.metadata.name }
        .sortedBy { it.metadata.name }
        .toList()

    private fun extractInstructions(content: String): String {
        val lines = content.split('\n')
        if (lines.firstOrNull()?.removeSuffix("\r") != "---") return content.trim()
        val end = (1 until lines.size).firstOrNull { lines[it].removeSuffix("\r") == "---" } ?: return content.trim()
        return lines.drop(end + 1).joinToString("\n").trim()
    }

    private data class SkillTextChunk(val text: String, val nextOffset: Int?)

    /** Read a bounded continuation chunk without splitting UTF-16 surrogate pairs. */
    private fun String.chunkAt(offset: Int): SkillTextChunk? {
        if (offset > length) return null
        if (offset > 0 && offset < length && this[offset - 1].code in 0xD800..0xDBFF && this[offset].code in 0xDC00..0xDFFF) {
            return null
        }
        val requestedEnd = minOf(length, offset + MAX_ACTIVATED_BODY_CHARS)
        val splitsPair = requestedEnd < length && requestedEnd > offset &&
            this[requestedEnd - 1].code in 0xD800..0xDBFF && this[requestedEnd].code in 0xDC00..0xDFFF
        val end = if (splitsPair) requestedEnd - 1 else requestedEnd
        return SkillTextChunk(
            text = substring(offset, end),
            nextOffset = end.takeIf { it < length },
        )
    }

    private fun String.escapeXml(): String = buildString(length) {
        for (character in this@escapeXml) {
            append(
                when (character) {
                    '&' -> "&amp;"
                    '<' -> "&lt;"
                    '>' -> "&gt;"
                    '"' -> "&quot;"
                    '\'' -> "&apos;"
                    else -> character.toString()
                },
            )
        }
    }

    private fun String.escapeXmlPrefix(maxEncodedChars: Int): String = buildString(minOf(length, maxEncodedChars)) {
        for (character in this@escapeXmlPrefix) {
            val escaped = when (character) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&apos;"
                else -> character.toString()
            }
            if (length + escaped.length > maxEncodedChars) break
            append(escaped)
        }
    }

    /** Publish exact imported paths so a model can request linked material without guessing. */
    private fun resourceIndex(paths: Set<String>, maxChars: Int): String = buildString {
        paths.sorted().forEach { path ->
            val escaped = path.escapeXml()
            val entry = "\n      <resource>$escaped</resource>"
            if (length + entry.length <= maxChars) append(entry)
        }
    }
}
