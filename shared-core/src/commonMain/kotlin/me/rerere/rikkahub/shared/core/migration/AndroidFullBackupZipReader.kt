package me.rerere.rikkahub.shared.core.migration

import io.github.yuroyami.archivekodec.ArchiveKodec
import io.github.yuroyami.archivekodec.security.ArchiveLimits
import io.github.yuroyami.archivekodec.security.ExtractionBudget
import kotlinx.coroutines.CancellationException

/** Validated files from Android 3.4.1 BackupManager's whole-app ZIP format. */
data class AndroidFullBackupArchive(
    val settingsJson: ByteArray,
    /** Opaque SQLite database bytes. This reader does not parse or import Room rows. */
    val databaseBytes: ByteArray?,
    /** Opaque matching WAL bytes, to be consumed with [databaseBytes] by SQLite on Android. */
    val walBytes: ByteArray?,
    /** Approved app-private payloads keyed by their original archive-relative path. */
    val files: Map<String, ByteArray>,
    /** Unrecognized entries ignored by Android BackupManager's restore selection. */
    val ignoredEntryNames: List<String>,
)

sealed interface AndroidFullBackupZipReadResult {
    data class Valid(val backup: AndroidFullBackupArchive) : AndroidFullBackupZipReadResult
    data class Invalid(val issues: List<String>) : AndroidFullBackupZipReadResult
}

/**
 * Reads the Android full-backup envelope without writing archive names to disk. Database data
 * remains opaque; platform SQLite validation, migration, WAL checkpointing, and publication are a
 * separate Android restore boundary.
 */
object AndroidFullBackupZipReader {
    const val SETTINGS_ENTRY = "settings.json"
    const val DATABASE_ENTRY = "rikka_hub.db"
    const val WAL_ENTRY = "rikka_hub-wal"
    const val SHM_ENTRY = "rikka_hub-shm"

    const val DEFAULT_MAX_ARCHIVE_BYTES = 512L * 1024 * 1024
    const val DEFAULT_MAX_ENTRY_BYTES = 512L * 1024 * 1024
    const val DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES = 1024L * 1024 * 1024
    const val DEFAULT_MAX_ENTRY_COUNT = 20_000
    const val DEFAULT_MAX_SETTINGS_BYTES = 16L * 1024 * 1024

    private val flatRoots = setOf("upload", "fonts")
    private val nestedRoots = setOf("skills", "media_creation")

    suspend fun read(
        archiveBytes: ByteArray,
        maxArchiveBytes: Long = DEFAULT_MAX_ARCHIVE_BYTES,
        maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
        maxTotalUncompressedBytes: Long = DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
        maxEntryCount: Int = DEFAULT_MAX_ENTRY_COUNT,
        maxSettingsBytes: Long = DEFAULT_MAX_SETTINGS_BYTES,
    ): AndroidFullBackupZipReadResult {
        if (maxArchiveBytes <= 0 || maxEntryBytes <= 0 || maxTotalUncompressedBytes <= 0 ||
            maxEntryCount <= 0 || maxSettingsBytes <= 0
        ) return invalid("backup archive limits are invalid")
        if (archiveBytes.size.toLong() > maxArchiveBytes) return invalid("backup archive exceeds the supported size")
        if (!archiveBytes.hasZipHeader()) return invalid("backup is not a supported ZIP file")

        return try {
            val limits = ArchiveLimits {
                maxUncompressedBytes = maxEntryBytes
                maxEntries = maxEntryCount
                rejectUnsafeNames = true
                rejectDuplicateNames = true
            }
            val reader = ArchiveKodec.open(archiveBytes, limits)
            try {
                val entries = reader.entries()
                if (entries.size > maxEntryCount) return invalid("backup contains too many entries")
                if (entries.map { it.name }.distinct().size != entries.size) return invalid("backup contains duplicate entries")
                if (entries.any { it.isEncrypted || it.isSymbolicLink || it.isHardLink }) {
                    return invalid("backup contains an unsupported entry type")
                }

                val budget = ExtractionBudget(maxTotalUncompressedBytes)
                var settings: ByteArray? = null
                var database: ByteArray? = null
                var wal: ByteArray? = null
                val files = linkedMapOf<String, ByteArray>()
                val ignored = mutableListOf<String>()

                entries.forEach { entry ->
                    if (entry.isDirectory) {
                        val path = entry.name.removeSuffix("/")
                        if (!isSafeArchivePath(path)) return invalid("backup contains an unsafe path")
                        return@forEach
                    }
                    if (!isSafeArchivePath(entry.name)) return invalid("backup contains an unsafe path")
                    when (entry.name) {
                        SETTINGS_ENTRY -> {
                            if (entry.size > maxSettingsBytes) return invalid("backup settings exceed the supported size")
                            settings = reader.read(entry, limits = limits, budget = budget)
                            if (settings!!.size.toLong() > maxSettingsBytes) return invalid("backup settings exceed the supported size")
                        }
                        DATABASE_ENTRY -> database = reader.read(entry, limits = limits, budget = budget)
                        WAL_ENTRY -> wal = reader.read(entry, limits = limits, budget = budget)
                        SHM_ENTRY -> ignored += entry.name // Android rebuilds this sidecar on restore.
                        else -> when (classifyPayloadPath(entry.name)) {
                            PayloadPath.APPROVED -> files[entry.name] = reader.read(entry, limits = limits, budget = budget)
                            PayloadPath.INVALID -> return invalid("backup contains an invalid app payload path")
                            PayloadPath.IGNORED -> ignored += entry.name
                        }
                    }
                }
                val settingsBytes = settings ?: return invalid("backup is missing settings.json")
                if (wal != null && database == null) return invalid("backup WAL has no matching database")
                AndroidFullBackupZipReadResult.Valid(
                    AndroidFullBackupArchive(settingsBytes, database, wal, files, ignored),
                )
            } finally {
                reader.close()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            invalid("backup archive is invalid or exceeds the supported limits")
        }
    }

    private fun classifyPayloadPath(path: String): PayloadPath {
        val root = path.substringBefore('/')
        if (root !in flatRoots && root !in nestedRoots) return PayloadPath.IGNORED
        if ('/' !in path) return PayloadPath.INVALID
        val relative = path.substringAfter('/')
        if (relative.isBlank()) return PayloadPath.INVALID
        if (root in flatRoots && '/' in relative) return PayloadPath.INVALID
        return PayloadPath.APPROVED
    }

    private fun isSafeArchivePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.startsWith('\\') || path.contains('\\') ||
            path.contains('\u0000') || path.contains(':')
        ) return false
        val segments = path.split('/')
        return segments.all { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun ByteArray.hasZipHeader(): Boolean =
        size >= 4 && this[0] == 0x50.toByte() && this[1] == 0x4b.toByte() &&
            this[2] == 0x03.toByte() && this[3] == 0x04.toByte()

    private enum class PayloadPath { APPROVED, INVALID, IGNORED }

    private fun invalid(issue: String) = AndroidFullBackupZipReadResult.Invalid(listOf(issue))
}
