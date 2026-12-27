package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.document.PlainTextDocumentImportResult
import me.rerere.rikkahub.shared.core.document.PlainTextDocumentImporter

/** Bytes read by a platform adapter from an app-owned file URI. Common code never opens files. */
data class ResolvedDocumentPayload(val bytes: ByteArray, val mediaType: String)

/** Platform boundary for reading an app-private document attachment. */
fun interface LocalDocumentResolver {
    fun resolve(uri: String, expectedMediaType: String?): ResolvedDocumentPayload?
}

internal fun resolveDocumentPrompt(part: ChatPart.Document, resolver: LocalDocumentResolver?): String {
    val resolved = resolver?.resolve(part.uri, part.mimeType)
        ?: throw ProviderRequestException(ProviderRequestProblem.INVALID_DOCUMENT_URI)
    val mediaType = resolved.mediaType.ifBlank { part.mimeType }
    return when (val imported = PlainTextDocumentImporter.importDocument(part.fileName, mediaType, resolved.bytes)) {
        is PlainTextDocumentImportResult.Imported -> buildString {
            append("Attached document: ")
            append(part.fileName.replace('\n', ' ').replace('\r', ' '))
            append("\n--- document text ---\n")
            append(imported.document.text)
            append("\n--- end document ---")
        }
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
