package me.rerere.rikkahub.shared.core.document

/** A decoded text document ready to be attached as model context. */
data class ImportedTextDocument(
    val fileName: String,
    val mediaType: String,
    val text: String,
)

sealed interface PlainTextDocumentImportResult {
    data class Imported(val document: ImportedTextDocument) : PlainTextDocumentImportResult
    data class Rejected(val reason: Reason) : PlainTextDocumentImportResult

    enum class Reason { EMPTY_NAME, UNSUPPORTED_MEDIA_TYPE, TOO_LARGE, INVALID_UTF8 }
}

/** Decodes bounded text based on explicit media type; it never guesses binary formats. */
object PlainTextDocumentImporter {
    const val DEFAULT_MAX_BYTES = 1_048_576

    fun importDocument(
        fileName: String,
        mediaType: String,
        bytes: ByteArray,
        maxBytes: Int = DEFAULT_MAX_BYTES,
    ): PlainTextDocumentImportResult {
        if (fileName.isBlank() || fileName.contains('\u0000')) {
            return PlainTextDocumentImportResult.Rejected(PlainTextDocumentImportResult.Reason.EMPTY_NAME)
        }
        if (!mediaType.isSupportedTextType()) {
            return PlainTextDocumentImportResult.Rejected(PlainTextDocumentImportResult.Reason.UNSUPPORTED_MEDIA_TYPE)
        }
        if (maxBytes < 0 || bytes.size > maxBytes) {
            return PlainTextDocumentImportResult.Rejected(PlainTextDocumentImportResult.Reason.TOO_LARGE)
        }
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: Exception) {
            return PlainTextDocumentImportResult.Rejected(PlainTextDocumentImportResult.Reason.INVALID_UTF8)
        }
        return PlainTextDocumentImportResult.Imported(
            ImportedTextDocument(fileName, mediaType.substringBefore(';').trim().lowercase(), text),
        )
    }

    private fun String.isSupportedTextType(): Boolean {
        val essence = substringBefore(';').trim().lowercase()
        return essence.startsWith("text/") || essence in setOf(
            "application/json",
            "application/xml",
            "application/yaml",
            "application/x-yaml",
        )
    }
}
