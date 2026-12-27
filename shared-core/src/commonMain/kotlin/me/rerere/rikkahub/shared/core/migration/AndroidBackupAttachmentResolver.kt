package me.rerere.rikkahub.shared.core.migration

/** One extracted archive entry; a list is used so duplicate names remain detectable. */
data class AndroidBackupAttachmentEntry(
    val archivePath: String,
    val bytes: ByteArray,
    val mediaType: String? = null,
)

sealed interface AndroidBackupAttachmentResolutionResult {
    data class Resolved(val attachments: List<OriginalConversationCapsuleAttachmentInput>) : AndroidBackupAttachmentResolutionResult
    data class Invalid(val issues: List<String>) : AndroidBackupAttachmentResolutionResult
}

/** Resolves Android file URLs using caller-provided source and archive roots. */
object AndroidBackupAttachmentResolver {
    fun resolve(
        filesDirFileUriPrefix: String,
        archiveRootPrefix: String,
        archiveEntries: List<AndroidBackupAttachmentEntry>,
        localFileUrls: Set<String>,
    ): AndroidBackupAttachmentResolutionResult {
        val issues = mutableListOf<String>()
        if (!isSafeFileUriPrefix(filesDirFileUriPrefix)) {
            return AndroidBackupAttachmentResolutionResult.Invalid(listOf("filesDir URI prefix is unsafe"))
        }
        val root = normalizeArchiveRoot(archiveRootPrefix)
            ?: return AndroidBackupAttachmentResolutionResult.Invalid(listOf("archive root prefix is unsafe"))

        val entriesByPath = mutableMapOf<String, AndroidBackupAttachmentEntry>()
        archiveEntries.forEach { entry ->
            if (!isSafeRelativePath(entry.archivePath)) {
                issues += "backup archive contains an unsafe entry path"
            } else if (entriesByPath.put(entry.archivePath, entry) != null) {
                issues += "backup archive contains duplicate entry paths"
            }
        }
        if (issues.isNotEmpty()) return AndroidBackupAttachmentResolutionResult.Invalid(issues.distinct())

        val mappedPaths = mutableSetOf<String>()
        val resolved = localFileUrls.sorted().mapNotNull { sourceUrl ->
            val relativePath = sourceUrl.removePrefix(filesDirFileUriPrefix)
            if (relativePath == sourceUrl || !isSafeRelativePath(relativePath)) {
                issues += "local attachment URL is outside the supplied filesDir prefix or unsafe"
                return@mapNotNull null
            }
            val archivePath = if (root.isEmpty()) relativePath else "$root/$relativePath"
            if (!mappedPaths.add(archivePath)) {
                issues += "multiple local URLs map to one backup entry"
                return@mapNotNull null
            }
            val entry = entriesByPath[archivePath]
            if (entry == null) {
                issues += "backup archive is missing a referenced attachment"
                return@mapNotNull null
            }
            OriginalConversationCapsuleAttachmentInput(
                sourceUrl = sourceUrl,
                fileName = relativePath.substringAfterLast('/'),
                mediaType = entry.mediaType,
                bytes = entry.bytes,
            )
        }
        return if (issues.isEmpty()) {
            AndroidBackupAttachmentResolutionResult.Resolved(resolved)
        } else {
            AndroidBackupAttachmentResolutionResult.Invalid(issues.distinct())
        }
    }

    private fun isSafeFileUriPrefix(prefix: String): Boolean =
        prefix.startsWith("file:///") && prefix.endsWith('/') &&
            '%' !in prefix && '\\' !in prefix && '?' !in prefix && '#' !in prefix &&
            prefix.removePrefix("file://").split('/').drop(1).dropLast(1).all { it.isNotBlank() && it != "." && it != ".." }

    private fun normalizeArchiveRoot(root: String): String? {
        if (root.isEmpty()) return ""
        val normalized = root.removeSuffix("/")
        return normalized.takeIf(::isSafeRelativePath)
    }

    private fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || '\\' in path || '%' in path || '?' in path || '#' in path || '\u0000' in path) {
            return false
        }
        return path.split('/').all { it.isNotBlank() && it != "." && it != ".." }
    }
}
