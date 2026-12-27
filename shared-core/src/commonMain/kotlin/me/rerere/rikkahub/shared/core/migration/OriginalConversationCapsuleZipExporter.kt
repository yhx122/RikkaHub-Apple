package me.rerere.rikkahub.shared.core.migration

import io.github.yuroyami.archivekodec.archive.zip.ZipMethod
import io.github.yuroyami.archivekodec.archive.zip.ZipWriter

data class ExportedOriginalConversationCapsuleZip(
    val archiveBytes: ByteArray,
    val manifestJson: String,
    val attachmentCount: Int,
)

sealed interface OriginalConversationCapsuleZipExportResult {
    data class Valid(val archive: ExportedOriginalConversationCapsuleZip) : OriginalConversationCapsuleZipExportResult
    data class Invalid(val issues: List<String>) : OriginalConversationCapsuleZipExportResult
}

/** Encodes the validated v1 manifest and payloads as a bounded, Android-compatible ZIP. */
object OriginalConversationCapsuleZipExporter {
    const val DEFAULT_MAX_ARCHIVE_BYTES = 288L * 1024 * 1024
    const val DEFAULT_MAX_ATTACHMENT_BYTES = 64L * 1024 * 1024
    const val DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES = 256L * 1024 * 1024
    const val DEFAULT_MAX_ATTACHMENT_COUNT = 256
    const val DEFAULT_MAX_MANIFEST_BYTES = 1024L * 1024

    fun export(
        conversation: OriginalConversationEntityRow,
        nodes: List<OriginalMessageNodeRow>,
        attachments: List<OriginalConversationCapsuleAttachmentInput>,
        unknownManifestFields: kotlinx.serialization.json.JsonObject = kotlinx.serialization.json.JsonObject(emptyMap()),
        maxArchiveBytes: Long = DEFAULT_MAX_ARCHIVE_BYTES,
        maxAttachmentBytes: Long = DEFAULT_MAX_ATTACHMENT_BYTES,
        maxTotalAttachmentBytes: Long = DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES,
        maxAttachmentCount: Int = DEFAULT_MAX_ATTACHMENT_COUNT,
        maxManifestBytes: Long = DEFAULT_MAX_MANIFEST_BYTES,
    ): OriginalConversationCapsuleZipExportResult {
        if (maxArchiveBytes <= 0 || maxAttachmentBytes <= 0 || maxTotalAttachmentBytes < 0 ||
            maxAttachmentCount < 0 || maxManifestBytes <= 0
        ) return invalid("capsule ZIP limits are invalid")
        if (attachments.size > maxAttachmentCount) return invalid("capsule has too many attachments")

        var totalAttachmentBytes = 0L
        attachments.forEach { attachment ->
            val size = attachment.bytes.size.toLong()
            if (size > maxAttachmentBytes) return invalid("attachment exceeds the supported size")
            if (size > maxTotalAttachmentBytes - totalAttachmentBytes) {
                return invalid("capsule attachments exceed the supported total size")
            }
            totalAttachmentBytes += size
        }

        val capsule = when (
            val exported = OriginalConversationCapsuleExporter.export(
                conversation,
                nodes,
                attachments,
                unknownManifestFields,
            )
        ) {
            is OriginalConversationCapsuleExportResult.Valid -> exported.capsule
            is OriginalConversationCapsuleExportResult.Invalid -> return OriginalConversationCapsuleZipExportResult.Invalid(exported.issues)
        }
        val manifestBytes = capsule.manifestJson.encodeToByteArray()
        if (manifestBytes.size.toLong() > maxManifestBytes) return invalid("manifest exceeds the supported size")

        // Stored entries cannot inflate during writing; reserve conservative per-entry ZIP headers.
        val predictedSize = manifestBytes.size.toLong() + totalAttachmentBytes + (capsule.archiveEntries.size + 1L) * ZIP_ENTRY_OVERHEAD_BYTES
        if (predictedSize > maxArchiveBytes) return invalid("capsule ZIP exceeds the supported size")

        val zipEntries = buildList {
            add(ZipWriter.FileSpec(OriginalConversationCapsuleZipImporter.MANIFEST_ENTRY, manifestBytes, ZipMethod.STORED))
            capsule.archiveEntries.forEach { (path, bytes) ->
                add(ZipWriter.FileSpec(path, bytes, ZipMethod.STORED))
            }
        }
        val archiveBytes = try {
            ZipWriter.write(zipEntries)
        } catch (_: Exception) {
            return invalid("capsule ZIP could not be encoded")
        }
        if (archiveBytes.size.toLong() > maxArchiveBytes) return invalid("capsule ZIP exceeds the supported size")
        return OriginalConversationCapsuleZipExportResult.Valid(
            ExportedOriginalConversationCapsuleZip(
                archiveBytes = archiveBytes,
                manifestJson = capsule.manifestJson,
                attachmentCount = capsule.archiveEntries.size,
            ),
        )
    }

    private fun invalid(issue: String) = OriginalConversationCapsuleZipExportResult.Invalid(listOf(issue))

    private const val ZIP_ENTRY_OVERHEAD_BYTES = 256L
}
