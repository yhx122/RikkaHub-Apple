package me.rerere.rikkahub.shared.core.document

import io.github.yuroyami.archivekodec.ArchiveKodec
import io.github.yuroyami.archivekodec.security.ArchiveLimits

/** Bounded EPUB 2/3 text extraction using the shared ZIP reader already used for imports. */
object EpubDocumentTextParser : StructuredDocumentParser {
    const val MAX_ARCHIVE_BYTES = StructuredDocumentTextImporter.DEFAULT_MAX_INPUT_BYTES
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024L
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 12 * 1024 * 1024L
    const val MAX_ENTRIES = 512
    private const val CONTAINER_PATH = "META-INF/container.xml"

    override fun extractText(bytes: ByteArray): String {
        require(bytes.size <= MAX_ARCHIVE_BYTES) { "EPUB exceeds the supported size" }
        require(bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) { "EPUB is not a ZIP archive" }
        val limits = ArchiveLimits {
            maxUncompressedBytes = MAX_ENTRY_BYTES
            maxEntries = MAX_ENTRIES
            rejectUnsafeNames = true
            rejectDuplicateNames = true
        }
        val reader = ArchiveKodec.open(bytes, limits)
        try {
            val entries = reader.entries()
            require(entries.size <= MAX_ENTRIES) { "EPUB contains too many entries" }
            require(entries.map { it.name }.distinct().size == entries.size) { "EPUB has duplicate entries" }
            require(entries.none { it.isEncrypted || it.isSymbolicLink || it.isHardLink }) { "EPUB contains unsupported entries" }
            require(entries.all { safePath(it.name.removeSuffix("/")) != null }) { "EPUB contains unsafe paths" }
            val files = entries.filterNot { it.isDirectory }.associateBy { it.name }
            var totalRead = 0L
            fun read(path: String): String {
                val entry = files[path] ?: error("EPUB package entry is missing")
                require(entry.size <= MAX_ENTRY_BYTES) { "EPUB entry exceeds the supported size" }
                totalRead += entry.size
                require(totalRead <= MAX_TOTAL_UNCOMPRESSED_BYTES) { "EPUB exceeds the extraction budget" }
                val raw = reader.read(entry, limits = limits)
                require(raw.size.toLong() <= MAX_ENTRY_BYTES && raw.size.toLong() <= entry.size) {
                    "EPUB entry exceeds the supported size"
                }
                return raw.decodeToString(throwOnInvalidSequence = true)
            }

            val container = read(CONTAINER_PATH)
            validateXml(container)
            val packagePath = firstTagAttribute(container, "rootfile", "full-path")
                ?.let(::decodePathReference)?.let(::safePath) ?: error("EPUB package path is invalid")
            val packageXml = read(packagePath)
            validateXml(packageXml)
            val manifest = tagStarts(packageXml, "item").mapNotNull { tag ->
                val id = attribute(tag, "id") ?: return@mapNotNull null
                val href = attribute(tag, "href") ?: return@mapNotNull null
                val mediaType = attribute(tag, "media-type") ?: return@mapNotNull null
                if (mediaType.equals("application/xhtml+xml", true) || mediaType.equals("text/html", true)) {
                    id to resolveReference(packagePath, href)
                } else null
            }.toMap()
            val spineIds = tagBody(packageXml, "spine")
                ?.let { body -> tagStarts(body, "itemref").mapNotNull { attribute(it, "idref") } }
                ?: error("EPUB spine is missing")
            require(spineIds.isNotEmpty()) { "EPUB has no readable spine content" }
            val paths = spineIds.map { id -> manifest[id] ?: error("EPUB spine references a missing item") }
            require(paths.distinct().size == paths.size) { "EPUB spine contains duplicate content" }
            return paths.map { path ->
                val document = read(path)
                validateXml(document)
                extractMarkupText(document)
            }.filter(String::isNotBlank).joinToString("\n\n")
        } finally {
            reader.close()
        }
    }

    private fun resolveReference(packagePath: String, reference: String): String {
        require(!reference.contains('#') && !reference.contains('?')) { "EPUB content reference is invalid" }
        val decoded = decodePathReference(reference)
        val parent = packagePath.substringBeforeLast('/', missingDelimiterValue = "")
        return safePath(if (parent.isEmpty()) decoded else "$parent/$decoded")
            ?: error("EPUB content path is unsafe")
    }

    private fun decodePathReference(value: String): String {
        require(value.isNotBlank() && !value.startsWith('/') && !value.contains('\\') && !value.contains(':'))
        val decoded = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            if (value[index] == '%') {
                val bytes = ArrayList<Byte>()
                while (index < value.length && value[index] == '%') {
                    require(index + 2 < value.length) { "Malformed EPUB path escape" }
                    val code = value.substring(index + 1, index + 3).toIntOrNull(16)
                        ?: error("Malformed EPUB path escape")
                    bytes += code.toByte()
                    index += 3
                }
                decoded.append(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true))
            } else {
                decoded.append(value[index])
                index++
            }
        }
        return decoded.toString().also {
            require(!it.startsWith('/') && !it.contains('\\') && !it.contains(':') && !it.contains('?') && !it.contains('#')) {
                "EPUB content reference is invalid"
            }
        }
    }

    private fun safePath(value: String): String? {
        if (value.isBlank() || value.startsWith('/') || value.startsWith('\\') || value.contains('\\') ||
            value.contains('\u0000') || value.contains(':')
        ) return null
        val segments = value.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return segments.joinToString("/")
    }

    private fun firstTagAttribute(xml: String, tag: String, name: String): String? =
        tagStarts(xml, tag).firstNotNullOfOrNull { attribute(it, name) }

    private fun attribute(tag: String, name: String): String? =
        Regex("(?:^|\\s)${Regex.escape(name)}\\s*=\\s*([\"'])([\\s\\S]*?)\\1", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(2)?.let(::decodeXmlEntities)

    private fun tagStarts(xml: String, name: String): List<String> =
        Regex("<${Regex.escape(name)}(?:\\s|/?>)[^>]*>", RegexOption.IGNORE_CASE).findAll(xml).map { it.value }.toList()

    private fun tagBody(xml: String, name: String): String? =
        Regex("<${Regex.escape(name)}(?:\\s[^>]*?)?>([\\s\\S]*?)</${Regex.escape(name)}\\s*>", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.getOrNull(1)

    private fun validateXml(xml: String) {
        require(xml.isNotBlank() && !xml.contains("<!ENTITY", ignoreCase = true)) {
            "EPUB XML is invalid or declares entities"
        }
        require(xml.trimStart().startsWith("<?xml", ignoreCase = true) || xml.trimStart().startsWith("<")) {
            "EPUB XML is malformed"
        }
    }

    private fun extractMarkupText(source: String): String {
        val body = tagBody(source, "body") ?: return ""
        val withoutUnsafeBlocks = body.replace(
            Regex("<(script|style|noscript)\\b[^>]*>[\\s\\S]*?</\\1\\s*>", RegexOption.IGNORE_CASE),
            " ",
        ).replace(Regex("<!--[\\s\\S]*?-->"), " ")
        val result = StringBuilder()
        val listCounters = mutableListOf<Int?>()
        val tokens = Regex("<!\\[CDATA\\[([\\s\\S]*?)]]>|</?[^>]+>|[^<]+")
        tokens.findAll(withoutUnsafeBlocks).forEach { match ->
            val token = match.value
            when {
                token.startsWith("<![CDATA[", ignoreCase = true) -> {
                    appendInlineText(result, token.removePrefix("<![CDATA[").removeSuffix("]]>") )
                }
                token.startsWith("<") -> {
                    val closing = token.startsWith("</")
                    val tagName = Regex("^</?([A-Za-z0-9:_-]+)").find(token)?.groupValues?.getOrNull(1)
                        ?.substringAfter(':')?.lowercase() ?: return@forEach
                    if (closing) {
                        when (tagName) {
                            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote" -> appendParagraphBreak(result)
                            "li" -> appendLineBreak(result)
                            "strong", "b" -> result.append("**")
                            "em", "i" -> result.append('*')
                            "ol", "ul" -> if (listCounters.isNotEmpty()) listCounters.removeAt(listCounters.lastIndex)
                        }
                    } else {
                        when (tagName) {
                            "p", "div" -> appendParagraphBreak(result)
                            "br" -> appendLineBreak(result)
                            "hr" -> {
                                appendParagraphBreak(result)
                                result.append("---")
                                appendParagraphBreak(result)
                            }
                            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                appendParagraphBreak(result)
                                result.append("#".repeat(tagName.last().digitToInt())).append(' ')
                            }
                            "strong", "b" -> result.append("**")
                            "em", "i" -> result.append('*')
                            "blockquote" -> {
                                appendParagraphBreak(result)
                                result.append("> ")
                            }
                            "ol" -> {
                                appendParagraphBreak(result)
                                listCounters.add(attribute(token, "start")?.toIntOrNull()?.minus(1) ?: 0)
                            }
                            "ul" -> {
                                appendParagraphBreak(result)
                                listCounters.add(null)
                            }
                            "li" -> {
                                appendLineBreak(result)
                                val parentCounter = listCounters.lastOrNull()
                                if (parentCounter == null) {
                                    result.append("- ")
                                } else {
                                    val next = parentCounter + 1
                                    listCounters[listCounters.lastIndex] = next
                                    result.append(next).append(". ")
                                }
                            }
                            "img" -> attribute(token, "alt")?.takeIf(String::isNotBlank)?.let { alt ->
                                result.append("[image: ").append(alt).append(']')
                            }
                        }
                    }
                }
                else -> appendInlineText(result, token)
            }
        }
        return result.toString().replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun appendInlineText(result: StringBuilder, value: String) {
        val text = decodeXmlEntities(value).replace(Regex("\\s+"), " ")
        if (text.isNotBlank()) result.append(text)
    }

    private fun appendLineBreak(result: StringBuilder) {
        while (result.isNotEmpty() && result.last() == ' ') result.setLength(result.length - 1)
        if (result.isNotEmpty() && result.last() != '\n') result.append('\n')
    }

    private fun appendParagraphBreak(result: StringBuilder) {
        appendLineBreak(result)
        if (result.isNotEmpty() && result.last() == '\n') result.append('\n')
    }

    private fun decodeXmlEntities(value: String): String = value.replace(Regex("&(#x[0-9a-f]+|#[0-9]+|amp|lt|gt|quot|apos);", RegexOption.IGNORE_CASE)) { match ->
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
