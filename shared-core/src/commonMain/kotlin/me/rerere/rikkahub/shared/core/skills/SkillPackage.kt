package me.rerere.rikkahub.shared.core.skills

/** A complete, bounded Agent Skill directory imported without retaining external file access. */
data class SkillPackage(
    val skillMarkdown: String,
    /** Relative slash-separated paths below the skill directory. `SKILL.md` lives in [skillMarkdown]. */
    val resources: Map<String, String> = emptyMap(),
)

sealed interface SkillPackageValidationResult {
    data object Valid : SkillPackageValidationResult
    data class Invalid(val error: SkillPackageValidationError) : SkillPackageValidationResult
}

enum class SkillPackageValidationError {
    TooManyFiles,
    InvalidPath,
    FileTooLarge,
    PackageTooLarge,
}

/** Resource reads are by exact imported path; no disk path or URI is retained by the Agent tool. */
object SkillPackageValidator {
    const val MAX_FILE_COUNT = 128
    const val MAX_FILE_BYTES = 1024 * 1024
    const val MAX_PACKAGE_BYTES = 8 * 1024 * 1024
    const val MAX_PATH_LENGTH = 512

    fun validate(packageContent: SkillPackage): SkillPackageValidationResult {
        if (packageContent.resources.size + 1 > MAX_FILE_COUNT) {
            return SkillPackageValidationResult.Invalid(SkillPackageValidationError.TooManyFiles)
        }
        val normalizedPaths = mutableSetOf<String>()
        var totalBytes = packageContent.skillMarkdown.encodeToByteArray().size
        if (totalBytes > MAX_FILE_BYTES) return SkillPackageValidationResult.Invalid(SkillPackageValidationError.FileTooLarge)
        for ((path, content) in packageContent.resources) {
            val normalizedPath = normalizeRelativePath(path)
                ?: return SkillPackageValidationResult.Invalid(SkillPackageValidationError.InvalidPath)
            if (normalizedPath.equals("SKILL.md", ignoreCase = true)) return SkillPackageValidationResult.Invalid(SkillPackageValidationError.InvalidPath)
            // Keep packages portable to the case-insensitive Apple filesystems used by iOS.
            if (!normalizedPaths.add(normalizedPath.lowercase())) return SkillPackageValidationResult.Invalid(SkillPackageValidationError.InvalidPath)
            val size = content.encodeToByteArray().size
            if (size > MAX_FILE_BYTES) return SkillPackageValidationResult.Invalid(SkillPackageValidationError.FileTooLarge)
            totalBytes += size
            if (totalBytes > MAX_PACKAGE_BYTES) return SkillPackageValidationResult.Invalid(SkillPackageValidationError.PackageTooLarge)
        }
        return SkillPackageValidationResult.Valid
    }

    /**
     * Canonicalizes harmless `.` path segments like Android's canonical file resolver does.
     * Parent traversal and all other unsafe forms remain invalid.
     */
    fun normalize(packageContent: SkillPackage): SkillPackage? {
        if (validate(packageContent) !is SkillPackageValidationResult.Valid) return null
        return packageContent.copy(
            resources = packageContent.resources.entries.associate { (path, content) ->
                normalizeRelativePath(path)!! to content
            },
        )
    }

    fun normalizeRelativePath(path: String): String? {
        if (path.isEmpty() || path.length > MAX_PATH_LENGTH || path.startsWith('/') || '\\' in path) return null
        if (path.any { it.code < 32 || it.code in 127..159 }) return null
        val segments = path.split('/')
        if (segments.any { it.isEmpty() || it == ".." }) return null
        return segments.filterNot { it == "." }.joinToString("/")
            .takeIf(::isSafeRelativePath)
    }

    fun isSafeRelativePath(path: String): Boolean {
        if (path.isEmpty() || path.length > MAX_PATH_LENGTH || path.startsWith('/') || '\\' in path) return false
        if (path.any { it.code < 32 || it.code in 127..159 }) return false
        val segments = path.split('/')
        return segments.all { segment -> segment.isNotEmpty() && segment != "." && segment != ".." }
    }
}
