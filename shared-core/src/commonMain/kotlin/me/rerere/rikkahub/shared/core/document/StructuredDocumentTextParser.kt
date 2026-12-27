package me.rerere.rikkahub.shared.core.document

/** Supported binary document formats that need a real platform or KMP parser. */
enum class StructuredDocumentFormat(val mediaType: String) {
    PDF("application/pdf"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    EPUB("application/epub+zip"),
}

data class ParsedDocumentText(
    val fileName: String,
    val format: StructuredDocumentFormat,
    val text: String,
    val truncated: Boolean = false,
)

sealed interface DocumentTextParseResult {
    data class Parsed(val document: ParsedDocumentText) : DocumentTextParseResult
    data class Rejected(val reason: Reason) : DocumentTextParseResult

    enum class Reason { EMPTY_NAME, INVALID_LIMIT, TOO_LARGE, UNSUPPORTED_FORMAT, PARSER_UNAVAILABLE, PARSE_FAILED, EMPTY_TEXT }
}

/** Adapter boundary for a real parser. Implementations must extract document text, not echo bytes or metadata. */
fun interface StructuredDocumentParser {
    fun extractText(bytes: ByteArray): String
}

/** Routes by explicit MIME and applies a common input/output size bound around platform parsers. */
class StructuredDocumentTextImporter(
    private val parsers: Map<StructuredDocumentFormat, StructuredDocumentParser>,
    private val maxInputBytes: Int = DEFAULT_MAX_INPUT_BYTES,
    private val maxOutputCharacters: Int = DEFAULT_MAX_OUTPUT_CHARACTERS,
) {
    fun importDocument(fileName: String, mediaType: String, bytes: ByteArray): DocumentTextParseResult {
        if (fileName.isBlank() || fileName.contains('\u0000')) {
            return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.EMPTY_NAME)
        }
        if (maxInputBytes < 0 || maxOutputCharacters < 0) {
            return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.INVALID_LIMIT)
        }
        if (bytes.size > maxInputBytes) {
            return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.TOO_LARGE)
        }
        val format = StructuredDocumentFormat.entries.firstOrNull {
            it.mediaType.equals(mediaType.substringBefore(';').trim(), ignoreCase = true)
        } ?: return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.UNSUPPORTED_FORMAT)
        val parser = parsers[format]
            ?: return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.PARSER_UNAVAILABLE)
        val text = try {
            parser.extractText(bytes)
        } catch (_: Exception) {
            return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.PARSE_FAILED)
        }
        if (text.isBlank()) return DocumentTextParseResult.Rejected(DocumentTextParseResult.Reason.EMPTY_TEXT)
        if (text.length > maxOutputCharacters) {
            return DocumentTextParseResult.Parsed(
                ParsedDocumentText(fileName, format, text.take(maxOutputCharacters), truncated = true),
            )
        }
        return DocumentTextParseResult.Parsed(ParsedDocumentText(fileName, format, text))
    }

    companion object {
        const val DEFAULT_MAX_INPUT_BYTES = 16 * 1024 * 1024
        const val DEFAULT_MAX_OUTPUT_CHARACTERS = 200_000
    }
}
