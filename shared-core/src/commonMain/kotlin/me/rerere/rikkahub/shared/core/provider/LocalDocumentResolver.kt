package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.document.DocumentTextParseResult
import me.rerere.rikkahub.shared.core.document.DocxDocumentTextParser
import me.rerere.rikkahub.shared.core.document.EpubDocumentTextParser
import me.rerere.rikkahub.shared.core.document.PptxDocumentTextParser
import me.rerere.rikkahub.shared.core.document.PlainTextDocumentImportResult
import me.rerere.rikkahub.shared.core.document.PlainTextDocumentImporter
import me.rerere.rikkahub.shared.core.document.StructuredDocumentFormat
import me.rerere.rikkahub.shared.core.document.StructuredDocumentParser
import me.rerere.rikkahub.shared.core.document.StructuredDocumentTextImporter

private val STRUCTURED_ATTACHMENT_PARSERS = mapOf(
    StructuredDocumentFormat.DOCX to DocxDocumentTextParser,
    StructuredDocumentFormat.PPTX to PptxDocumentTextParser,
    StructuredDocumentFormat.EPUB to EpubDocumentTextParser,
)

/** Bytes read by a platform adapter from an app-owned file URI. Common code never opens files. */
data class ResolvedDocumentPayload(
    val bytes: ByteArray,
    val mediaType: String,
    /** Optional platform parser for formats whose native implementation is unavailable in common code. */
    val structuredParser: StructuredDocumentParser? = null,
)

/** Platform boundary for reading an app-private document attachment. */
fun interface LocalDocumentResolver {
    fun resolve(uri: String, expectedMediaType: String?): ResolvedDocumentPayload?
}

internal fun resolveDocumentPrompt(part: ChatPart.Document, resolver: LocalDocumentResolver?): String {
    val resolved = resolver?.resolve(part.uri, part.mimeType)
        ?: throw ProviderRequestException(ProviderRequestProblem.INVALID_DOCUMENT_URI)
    val mediaType = resolved.mediaType.ifBlank { part.mimeType }
    val cleanMediaType = mediaType.substringBefore(';').trim()
    val structuredFormat = StructuredDocumentFormat.entries.firstOrNull {
        it.mediaType.equals(cleanMediaType, ignoreCase = true)
    }
    var truncated = false
    val text = if (structuredFormat != null) {
        when (
            val imported = StructuredDocumentTextImporter(
                STRUCTURED_ATTACHMENT_PARSERS + listOfNotNull(
                    resolved.structuredParser?.let { parser -> structuredFormat to parser },
                ).toMap(),
            ).importDocument(part.fileName, mediaType, resolved.bytes)
        ) {
            is DocumentTextParseResult.Parsed -> {
                truncated = imported.document.truncated
                imported.document.text
            }
            is DocumentTextParseResult.Rejected -> when (imported.reason) {
                DocumentTextParseResult.Reason.UNSUPPORTED_FORMAT,
                DocumentTextParseResult.Reason.PARSER_UNAVAILABLE ->
                    throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_DOCUMENT_FORMAT)
                DocumentTextParseResult.Reason.EMPTY_NAME,
                DocumentTextParseResult.Reason.INVALID_LIMIT,
                DocumentTextParseResult.Reason.TOO_LARGE,
                DocumentTextParseResult.Reason.PARSE_FAILED,
                DocumentTextParseResult.Reason.EMPTY_TEXT ->
                    throw ProviderRequestException(ProviderRequestProblem.INVALID_DOCUMENT_CONTENT)
            }
        }
    } else {
        when (val imported = PlainTextDocumentImporter.importDocument(part.fileName, mediaType, resolved.bytes)) {
            is PlainTextDocumentImportResult.Imported -> imported.document.text
            is PlainTextDocumentImportResult.Rejected -> when (imported.reason) {
                PlainTextDocumentImportResult.Reason.UNSUPPORTED_MEDIA_TYPE ->
                    throw ProviderRequestException(ProviderRequestProblem.UNSUPPORTED_DOCUMENT_FORMAT)
                PlainTextDocumentImportResult.Reason.TOO_LARGE,
                PlainTextDocumentImportResult.Reason.INVALID_UTF8,
                PlainTextDocumentImportResult.Reason.EMPTY_NAME ->
                    throw ProviderRequestException(ProviderRequestProblem.INVALID_DOCUMENT_CONTENT)
            }
        }
    }
    return buildString {
        append("Attached document: ")
        append(part.fileName.replace('\n', ' ').replace('\r', ' '))
        append("\n--- document text ---\n")
        append(text)
        if (truncated) {
            append("\n[Document text truncated at the supported context limit; remaining content was not included.]")
        }
        append("\n--- end document ---")
    }
}
