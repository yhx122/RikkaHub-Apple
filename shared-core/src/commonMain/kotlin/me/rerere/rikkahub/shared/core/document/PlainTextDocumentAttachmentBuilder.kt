package me.rerere.rikkahub.shared.core.document

import me.rerere.rikkahub.shared.core.chat.ChatPart

sealed interface PlainTextDocumentAttachmentBuildResult {
    data class Built(val part: ChatPart.Document, val decodedText: String) : PlainTextDocumentAttachmentBuildResult
    data class Rejected(val reason: Reason) : PlainTextDocumentAttachmentBuildResult

    enum class Reason { INVALID_URI, DOCUMENT_REJECTED }
}

/** Builds a provider-visible document part only after the shared bounded text importer accepts it. */
object PlainTextDocumentAttachmentBuilder {
    fun build(
        uri: String,
        fileName: String,
        mediaType: String,
        bytes: ByteArray,
        maxBytes: Int = PlainTextDocumentImporter.DEFAULT_MAX_BYTES,
    ): PlainTextDocumentAttachmentBuildResult {
        if (!uri.startsWith("file://") || uri.contains('\u0000')) {
            return PlainTextDocumentAttachmentBuildResult.Rejected(
                PlainTextDocumentAttachmentBuildResult.Reason.INVALID_URI,
            )
        }
        return when (val imported = PlainTextDocumentImporter.importDocument(fileName, mediaType, bytes, maxBytes)) {
            is PlainTextDocumentImportResult.Rejected ->
                PlainTextDocumentAttachmentBuildResult.Rejected(
                    PlainTextDocumentAttachmentBuildResult.Reason.DOCUMENT_REJECTED,
                )
            is PlainTextDocumentImportResult.Imported -> PlainTextDocumentAttachmentBuildResult.Built(
                part = ChatPart.Document(uri, imported.document.fileName, imported.document.mediaType),
                decodedText = imported.document.text,
            )
        }
    }
}
