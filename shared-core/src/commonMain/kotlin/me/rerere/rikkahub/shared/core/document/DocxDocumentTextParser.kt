package me.rerere.rikkahub.shared.core.document

import io.github.yuroyami.archivekodec.ArchiveKodec
import io.github.yuroyami.archivekodec.security.ArchiveLimits

/** Bounded text extraction from the main WordprocessingML document part of a DOCX package. */
object DocxDocumentTextParser : StructuredDocumentParser {
    const val MAX_ARCHIVE_BYTES = StructuredDocumentTextImporter.DEFAULT_MAX_INPUT_BYTES
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024L
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 12 * 1024 * 1024L
    const val MAX_ENTRIES = 512

    private const val CONTENT_TYPES_PATH = "[Content_Types].xml"
    private const val DOCUMENT_PATH = "word/document.xml"
    private const val MAIN_CONTENT_TYPE =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
    private val bodyTag = Regex("<w:body(?:\\s[^>]*?)?>([\\s\\S]*?)</w:body\\s*>", RegexOption.IGNORE_CASE)
    private val textTokens = Regex(
        "<w:t(?:\\s[^>]*)?>([\\s\\S]*?)</w:t>|<w:tab(?:\\s[^>]*)?\\s*/>|<w:br(?:\\s[^>]*)?\\s*/>|</w:p\\s*>",
        RegexOption.IGNORE_CASE,
    )

    override fun extractText(bytes: ByteArray): String {
        require(bytes.size <= MAX_ARCHIVE_BYTES) { "DOCX exceeds the supported size" }
        require(bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) {
            "DOCX is not a ZIP archive"
        }
        val limits = ArchiveLimits {
            maxUncompressedBytes = MAX_ENTRY_BYTES
            maxEntries = MAX_ENTRIES
            rejectUnsafeNames = true
            rejectDuplicateNames = true
        }
        val reader = ArchiveKodec.open(bytes, limits)
        try {
            val entries = reader.entries()
            require(entries.size <= MAX_ENTRIES) { "DOCX contains too many entries" }
            require(entries.map { it.name }.distinct().size == entries.size) { "DOCX has duplicate entries" }
            require(entries.none { it.isEncrypted || it.isSymbolicLink || it.isHardLink }) {
                "DOCX contains unsupported entries"
            }
            require(entries.all { safePath(it.name.removeSuffix("/")) != null }) { "DOCX contains unsafe paths" }
            val files = entries.filterNot { it.isDirectory }.associateBy { it.name }
            var totalRead = 0L
            fun read(path: String): String {
                val entry = files[path] ?: error("DOCX package entry is missing")
                require(entry.size <= MAX_ENTRY_BYTES) { "DOCX entry exceeds the supported size" }
                totalRead += entry.size
                require(totalRead <= MAX_TOTAL_UNCOMPRESSED_BYTES) { "DOCX exceeds the extraction budget" }
                val raw = reader.read(entry, limits = limits)
                require(raw.size.toLong() <= MAX_ENTRY_BYTES && raw.size.toLong() <= entry.size) {
                    "DOCX entry exceeds the supported size"
                }
                return raw.decodeToString(throwOnInvalidSequence = true)
            }

            val contentTypes = read(CONTENT_TYPES_PATH)
            validateXml(contentTypes)
            require(
                contentTypes.contains("PartName=\"/$DOCUMENT_PATH\"", ignoreCase = true) &&
                    contentTypes.contains("ContentType=\"$MAIN_CONTENT_TYPE\"", ignoreCase = true),
            ) { "DOCX main document content type is missing" }
            val documentXml = read(DOCUMENT_PATH)
            validateXml(documentXml)
            val body = bodyTag.find(documentXml)?.groupValues?.getOrNull(1)
                ?: error("DOCX document body is missing")
            return extractBodyText(body)
        } finally {
            reader.close()
        }
    }

    private fun extractBodyText(body: String): String {
        val result = StringBuilder()
        textTokens.findAll(body).forEach { match ->
            when {
                match.groups[1] != null -> result.append(decodeXmlEntities(match.groupValues[1]))
                match.value.startsWith("</w:p", ignoreCase = true) -> {
                    while (result.isNotEmpty() && result.last().isWhitespace() && result.last() != '\n') {
                        result.setLength(result.length - 1)
                    }
                    if (result.isNotEmpty() && result.last() != '\n') result.append('\n')
                }
                match.value.startsWith("<w:tab", ignoreCase = true) -> result.append('\t')
                match.value.startsWith("<w:br", ignoreCase = true) -> result.append('\n')
            }
        }
        return result.toString().trim()
    }

    private fun safePath(value: String): String? {
        if (value.isBlank() || value.startsWith('/') || value.startsWith('\\') || value.contains('\\') ||
            value.contains('\u0000') || value.contains(':')
        ) return null
        val segments = value.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return segments.joinToString("/")
    }

    private fun validateXml(xml: String) {
        require(xml.isNotBlank() && !xml.contains("<!ENTITY", ignoreCase = true)) {
            "DOCX XML is invalid or declares entities"
        }
        require(xml.trimStart().startsWith("<?xml", ignoreCase = true) || xml.trimStart().startsWith("<")) {
            "DOCX XML is malformed"
        }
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
