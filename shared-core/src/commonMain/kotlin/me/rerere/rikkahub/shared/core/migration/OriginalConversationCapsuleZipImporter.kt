package me.rerere.rikkahub.shared.core.migration

import io.github.yuroyami.archivekodec.ArchiveKodec
import io.github.yuroyami.archivekodec.security.ArchiveLimits
import io.github.yuroyami.archivekodec.security.ExtractionBudget
import kotlinx.coroutines.CancellationException

/** Reads the v1 capsule ZIP envelope without extracting archive names to a filesystem. */
object OriginalConversationCapsuleZipImporter {
    const val MANIFEST_ENTRY = "manifest.json"
    const val DEFAULT_MAX_ARCHIVE_BYTES = 288L * 1024 * 1024
    const val DEFAULT_MAX_ATTACHMENT_BYTES = 64L * 1024 * 1024
    // Match the exporter's attachment budget plus the bounded manifest entry.
    const val DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES = 257L * 1024 * 1024
    const val DEFAULT_MAX_ENTRY_COUNT = 512
    const val DEFAULT_MAX_MANIFEST_BYTES = 1024L * 1024

    suspend fun importZip(
        archiveBytes: ByteArray,
        fileStore: ConversationCapsuleFileStore,
        maxArchiveBytes: Long = DEFAULT_MAX_ARCHIVE_BYTES,
        maxAttachmentBytes: Long = DEFAULT_MAX_ATTACHMENT_BYTES,
        maxTotalUncompressedBytes: Long = DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
        maxEntryCount: Int = DEFAULT_MAX_ENTRY_COUNT,
        maxManifestBytes: Long = DEFAULT_MAX_MANIFEST_BYTES,
    ): OriginalConversationCapsuleImportResult {
        if (maxArchiveBytes <= 0 || maxAttachmentBytes <= 0 || maxTotalUncompressedBytes <= 0 ||
            maxEntryCount <= 0 || maxManifestBytes <= 0
        ) {
            return invalid("archive import limits are invalid")
        }
        if (archiveBytes.size.toLong() > maxArchiveBytes) return invalid("archive exceeds the supported size")
        if (!archiveBytes.hasZipLocalHeader()) return invalid("archive is not a supported ZIP file")

        val decoded = try {
            val limits = ArchiveLimits {
                maxUncompressedBytes = maxAttachmentBytes
                maxEntries = maxEntryCount
                rejectUnsafeNames = true
                rejectDuplicateNames = true
            }
            val reader = ArchiveKodec.open(archiveBytes, limits)
            try {
                val entries = reader.entries()
                if (entries.size > maxEntryCount) return invalid("archive contains too many entries")
                if (entries.map { it.name }.distinct().size != entries.size) {
                    return invalid("archive contains duplicate entries")
                }

                val manifestEntries = entries.filter { it.name == MANIFEST_ENTRY && !it.isDirectory }
                if (manifestEntries.size != 1) return invalid("archive must contain exactly one manifest")
                val manifestEntry = manifestEntries.single()
                if (manifestEntry.isEncrypted || manifestEntry.isSymbolicLink || manifestEntry.isHardLink) {
                    return invalid("archive contains an unsupported manifest entry")
                }
                if (manifestEntry.size > maxManifestBytes) return invalid("manifest exceeds the supported size")

                val payloadEntries = entries.filter { it !== manifestEntry && !it.isDirectory }
                if (payloadEntries.any { it.isEncrypted || it.isSymbolicLink || it.isHardLink }) {
                    return invalid("archive contains an unsupported payload entry")
                }
                if (payloadEntries.any { !isSafePayloadPath(it.name) }) {
                    return invalid("archive contains an unsafe payload path")
                }

                val budget = ExtractionBudget(maxTotalUncompressedBytes)
                val manifestBytes = reader.read(manifestEntry, limits = limits, budget = budget)
                if (manifestBytes.size.toLong() > maxManifestBytes) return invalid("manifest exceeds the supported size")
                val manifest = try {
                    manifestBytes.decodeToString(throwOnInvalidSequence = true)
                } catch (_: Exception) {
                    return invalid("manifest is not valid UTF-8")
                }

                val payloads = linkedMapOf<String, ByteArray>()
                payloadEntries.forEach { entry ->
                    if (entry.size > maxAttachmentBytes) return invalid("attachment exceeds the supported size")
                    payloads[entry.name] = reader.read(entry, limits = limits, budget = budget)
                }
                manifest to payloads
            } finally {
                reader.close()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return invalid("archive is invalid or exceeds the supported limits")
        }

        return OriginalConversationCapsuleImporter.importCapsule(decoded.first, decoded.second, fileStore)
    }

    private fun isSafePayloadPath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.startsWith('\\') || path.contains('\\') ||
            path.contains('\u0000') || path.contains(':')
        ) return false
        val segments = path.split('/')
        return segments.all { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun ByteArray.hasZipLocalHeader(): Boolean =
        size >= 4 && this[0] == 0x50.toByte() && this[1] == 0x4b.toByte() &&
            this[2] == 0x03.toByte() && this[3] == 0x04.toByte()

    private fun invalid(issue: String) = OriginalConversationCapsuleImportResult.Invalid(listOf(issue))
}
