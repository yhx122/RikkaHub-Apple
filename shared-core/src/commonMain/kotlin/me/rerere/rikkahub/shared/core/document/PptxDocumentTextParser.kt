package me.rerere.rikkahub.shared.core.document

import io.github.yuroyami.archivekodec.ArchiveKodec
import io.github.yuroyami.archivekodec.security.ArchiveLimits

/** Bounded text extraction from PowerPoint Open XML packages. */
object PptxDocumentTextParser : StructuredDocumentParser {
    const val MAX_ARCHIVE_BYTES = StructuredDocumentTextImporter.DEFAULT_MAX_INPUT_BYTES
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024L
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 12 * 1024 * 1024L
    const val MAX_ENTRIES = 512
    private const val PRESENTATION_PATH = "ppt/presentation.xml"
    private const val RELATIONSHIPS_PATH = "ppt/_rels/presentation.xml.rels"

    override fun extractText(bytes: ByteArray): String {
        require(bytes.size <= MAX_ARCHIVE_BYTES) { "PPTX exceeds the supported size" }
        require(bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) { "PPTX is not a ZIP archive" }
        val limits = ArchiveLimits {
            maxUncompressedBytes = MAX_ENTRY_BYTES
            maxEntries = MAX_ENTRIES
            rejectUnsafeNames = true
            rejectDuplicateNames = true
        }
        val reader = ArchiveKodec.open(bytes, limits)
        try {
            val entries = reader.entries()
            require(entries.size <= MAX_ENTRIES) { "PPTX contains too many entries" }
            require(entries.map { it.name }.distinct().size == entries.size) { "PPTX has duplicate entries" }
            require(entries.none { it.isEncrypted || it.isSymbolicLink || it.isHardLink }) { "PPTX contains unsupported entries" }
            require(entries.all { safeArchivePath(it.name.removeSuffix("/")) != null }) { "PPTX contains unsafe paths" }
            val files = entries.filterNot { it.isDirectory }.associateBy { it.name }
            var totalRead = 0L
            fun read(path: String): String {
                val entry = files[path] ?: error("PPTX package entry is missing")
                require(entry.size <= MAX_ENTRY_BYTES) { "PPTX entry exceeds the supported size" }
                totalRead += entry.size
                require(totalRead <= MAX_TOTAL_UNCOMPRESSED_BYTES) { "PPTX exceeds the extraction budget" }
                val raw = reader.read(entry, limits = limits)
                require(raw.size.toLong() <= MAX_ENTRY_BYTES && raw.size.toLong() <= entry.size) {
                    "PPTX entry exceeds the supported size"
                }
                return raw.decodeToString(throwOnInvalidSequence = true)
            }

            val presentation = read(PRESENTATION_PATH)
            validateXml(presentation)
            val relationships = read(RELATIONSHIPS_PATH)
            validateXml(relationships)
            val slidePathsById = tagStarts(relationships, "Relationship").mapNotNull { tag ->
                val id = attribute(tag, "Id") ?: return@mapNotNull null
                val type = attribute(tag, "Type") ?: return@mapNotNull null
                if (!type.endsWith("/slide", ignoreCase = true)) return@mapNotNull null
                val target = attribute(tag, "Target") ?: return@mapNotNull null
                id to resolveSlideTarget(target)
            }.toMap()
            val slideIds = tagStarts(presentation, "p:sldId").mapNotNull { attribute(it, "r:id") }
            require(slideIds.isNotEmpty()) { "PPTX has no slides" }
            val slidePaths = slideIds.map { id -> slidePathsById[id] ?: error("PPTX slide relationship is missing") }
            require(slidePaths.distinct().size == slidePaths.size) { "PPTX presentation repeats a slide" }
            return slidePaths.joinToString(" ") { path ->
                val slide = read(path)
                validateXml(slide)
                extractSlideText(slide)
            }.trim()
        } finally {
            reader.close()
        }
    }

    private fun resolveSlideTarget(target: String): String {
        require(target.isNotBlank() && !target.contains('\\') && !target.contains(':') &&
            !target.contains('?') && !target.contains('#')) { "PPTX slide target is invalid" }
        val base = if (target.startsWith('/')) emptyList() else listOf("ppt")
        val path = target.removePrefix("/")
        val segments = base.toMutableList()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) error("PPTX slide target escapes the package") else segments.removeAt(segments.lastIndex)
                else -> segments += segment
            }
        }
        require(segments.isNotEmpty()) { "PPTX slide target is invalid" }
        return segments.joinToString("/").also { require(safeArchivePath(it) != null) }
    }

    private fun safeArchivePath(value: String): String? {
        if (value.isBlank() || value.startsWith('/') || value.startsWith('\\') || value.contains('\\') ||
            value.contains('\u0000') || value.contains(':')) return null
        val segments = value.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return segments.joinToString("/")
    }

    private fun tagStarts(xml: String, name: String): List<String> =
        Regex("<${Regex.escape(name)}(?:\\s|/?>)[^>]*>", RegexOption.IGNORE_CASE).findAll(xml).map { it.value }.toList()

    private fun attribute(tag: String, name: String): String? =
        Regex("(?:^|\\s)${Regex.escape(name)}\\s*=\\s*([\"'])([\\s\\S]*?)\\1", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(2)?.let(::decodeXmlEntities)

    private fun validateXml(xml: String) {
        require(xml.isNotBlank() && !xml.contains("<!ENTITY", ignoreCase = true)) {
            "PPTX XML is invalid or declares entities"
        }
        require(xml.trimStart().startsWith("<?xml", ignoreCase = true) || xml.trimStart().startsWith("<")) {
            "PPTX XML is malformed"
        }
    }

    private fun extractSlideText(xml: String): String {
        val textRuns = Regex("<a:t(?:\\s[^>]*)?>([\\s\\S]*?)</a:t\\s*>", RegexOption.IGNORE_CASE)
            .findAll(xml).map { decodeXmlEntities(it.groupValues[1]) }
        return textRuns.joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }

    private fun decodeXmlEntities(value: String): String = value.replace(
        Regex("&(#x[0-9a-f]+|#[0-9]+|amp|lt|gt|quot|apos);", RegexOption.IGNORE_CASE),
    ) { match ->
        val entity = match.groupValues[1]
        when {
            entity.equals("amp", true) -> "&"
            entity.equals("lt", true) -> "<"
            entity.equals("gt", true) -> ">"
            entity.equals("quot", true) -> "\""
            entity.equals("apos", true) -> "'"
            else -> {
                val codePoint = if (entity.startsWith("#x", true)) entity.drop(2).toIntOrNull(16) else entity.drop(1).toIntOrNull()
                codePoint?.takeIf { it in 1..0x10ffff && it !in 0xd800..0xdfff }?.let(::fromCodePoint) ?: ""
            }
        }
    }

    private fun fromCodePoint(codePoint: Int): String = if (codePoint <= 0xffff) {
        codePoint.toChar().toString()
    } else {
        val scalar = codePoint - 0x10000
        charArrayOf(((scalar shr 10) + 0xd800).toChar(), ((scalar and 0x3ff) + 0xdc00).toChar()).concatToString()
    }
}
