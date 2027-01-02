package me.rerere.rikkahub.shared.core.skills

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A user installed SKILL.md document and its local enablement setting. */
data class StoredSkill(
    val content: String,
    val enabled: Boolean = false,
    val resources: Map<String, String> = emptyMap(),
)

/** Stores user skills as one snapshot. A false write must leave the previous snapshot intact. */
interface SkillStore {
    suspend fun read(): List<StoredSkill>
    suspend fun write(skills: List<StoredSkill>): Boolean
}

data class IndexedSkill(
    val metadata: SkillFrontmatter,
    val content: String,
    val enabled: Boolean,
    val resources: Map<String, String> = emptyMap(),
)

sealed interface SkillRepositoryResult {
    data class Success(val skills: List<IndexedSkill>) : SkillRepositoryResult
    data class Failure(val reason: Reason) : SkillRepositoryResult

    enum class Reason {
        INVALID_SKILL,
        ALREADY_EXISTS,
        NOT_FOUND,
        PERSISTENCE_FAILED,
    }
}

/** A chat cannot safely apply an assistant's selected Skills when their catalog is unavailable. */
class SkillRepositoryUnavailableException(
    val reason: SkillRepositoryResult.Reason,
) : IllegalStateException("Installed Skills are unavailable: ${reason.name.lowercase()}")

/** Validates actual SKILL.md files and commits catalog changes only after the store accepts them. */
class SkillsRepository(private val store: SkillStore) {
    private val mutex = Mutex()
    private var initialized = false
    private var documents: List<StoredSkill> = emptyList()

    suspend fun load(): SkillRepositoryResult = mutex.withLock {
        val loaded = try {
            store.read()
        } catch (_: Exception) {
            invalidateSnapshot()
            return@withLock SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        }
        if (loaded.any { it.validMetadata() == null || it.validPackage() == null } ||
            loaded.mapNotNull { it.validMetadata()?.name }.distinct().size != loaded.size
        ) {
            invalidateSnapshot()
            return@withLock SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.INVALID_SKILL)
        }
        documents = loaded.toList()
        initialized = true
        SkillRepositoryResult.Success(index(documents))
    }

    /** Returns enabled skills, optionally restricted to the names selected by one assistant. */
    suspend fun enabledSkills(names: Set<String>? = null): List<IndexedSkill> {
        if (names != null && names.isEmpty()) return emptyList()
        return when (val result = load()) {
            is SkillRepositoryResult.Success -> result.skills
                .filter { it.enabled && (names == null || it.metadata.name in names) }
            is SkillRepositoryResult.Failure -> throw SkillRepositoryUnavailableException(result.reason)
        }
    }

    suspend fun install(content: String, enabled: Boolean = false): SkillRepositoryResult = mutex.withLock {
        installLocked(SkillPackage(content), enabled)
    }

    /** Installs all files from a skill directory as app-owned content. */
    suspend fun install(skillPackage: SkillPackage, enabled: Boolean = false): SkillRepositoryResult = mutex.withLock {
        installLocked(skillPackage, enabled)
    }

    private suspend fun installLocked(skillPackage: SkillPackage, enabled: Boolean): SkillRepositoryResult {
        ensureLoaded() ?: return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        val metadata = (SkillValidator.validate(skillPackage.skillMarkdown) as? SkillValidationResult.Valid)?.metadata
            ?: return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.INVALID_SKILL)
        val normalizedPackage = SkillPackageValidator.normalize(skillPackage)
            ?: return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.INVALID_SKILL)
        if (documents.any { it.validMetadata()?.name == metadata.name }) {
            return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.ALREADY_EXISTS)
        }
        return persist(documents + StoredSkill(skillPackage.skillMarkdown, enabled, normalizedPackage.resources))
    }

    /** Replaces an installed document with the same validated name, preserving its enablement state. */
    suspend fun replace(content: String): SkillRepositoryResult = mutex.withLock {
        replaceLocked(SkillPackage(content))
    }

    /** Replaces the complete imported directory while retaining its enablement setting. */
    suspend fun replace(skillPackage: SkillPackage): SkillRepositoryResult = mutex.withLock {
        replaceLocked(skillPackage)
    }

    private suspend fun replaceLocked(skillPackage: SkillPackage): SkillRepositoryResult {
        ensureLoaded() ?: return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        val metadata = (SkillValidator.validate(skillPackage.skillMarkdown) as? SkillValidationResult.Valid)?.metadata
            ?: return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.INVALID_SKILL)
        val normalizedPackage = SkillPackageValidator.normalize(skillPackage)
            ?: return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.INVALID_SKILL)
        val targetIndex = documents.indexOfFirst { it.validMetadata()?.name == metadata.name }
        if (targetIndex < 0) return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.NOT_FOUND)
        return persist(documents.toMutableList().also { existing ->
            existing[targetIndex] = existing[targetIndex].copy(
                content = normalizedPackage.skillMarkdown,
                resources = normalizedPackage.resources,
            )
        })
    }

    suspend fun setEnabled(name: String, enabled: Boolean): SkillRepositoryResult = mutex.withLock {
        ensureLoaded() ?: return@withLock SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        val targetIndex = documents.indexOfFirst { it.validMetadata()?.name == name }
        if (targetIndex < 0) return@withLock SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.NOT_FOUND)
        if (documents[targetIndex].enabled == enabled) return@withLock SkillRepositoryResult.Success(index(documents))
        persist(documents.toMutableList().also { it[targetIndex] = it[targetIndex].copy(enabled = enabled) })
    }

    suspend fun delete(name: String): SkillRepositoryResult = mutex.withLock {
        ensureLoaded() ?: return@withLock SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        val targetIndex = documents.indexOfFirst { it.validMetadata()?.name == name }
        if (targetIndex < 0) return@withLock SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.NOT_FOUND)
        persist(documents.toMutableList().also { it.removeAt(targetIndex) })
    }

    private suspend fun ensureLoaded(): Boolean? {
        if (initialized) return true
        val loaded = try {
            store.read()
        } catch (_: Exception) {
            return null
        }
        if (loaded.any { it.validMetadata() == null || it.validPackage() == null } ||
            loaded.mapNotNull { it.validMetadata()?.name }.distinct().size != loaded.size
        ) return null
        documents = loaded.toList()
        initialized = true
        return true
    }

    private fun invalidateSnapshot() {
        documents = emptyList()
        initialized = false
    }

    private suspend fun persist(next: List<StoredSkill>): SkillRepositoryResult {
        val snapshot = next.toList()
        val saved = try {
            store.write(snapshot)
        } catch (_: Exception) {
            false
        }
        if (!saved) return SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        documents = snapshot
        return SkillRepositoryResult.Success(index(snapshot))
    }

    private fun index(source: List<StoredSkill>): List<IndexedSkill> = source.mapNotNull { stored ->
        val metadata = stored.validMetadata() ?: return@mapNotNull null
        val normalizedPackage = SkillPackageValidator.normalize(SkillPackage(stored.content, stored.resources))
            ?: return@mapNotNull null
        IndexedSkill(metadata, stored.content, stored.enabled, normalizedPackage.resources)
    }

    private fun StoredSkill.validMetadata(): SkillFrontmatter? =
        (SkillValidator.validate(content) as? SkillValidationResult.Valid)?.metadata

    private fun StoredSkill.validPackage(): SkillPackage? =
        SkillPackage(content, resources).takeIf { SkillPackageValidator.validate(it) is SkillPackageValidationResult.Valid }
}
