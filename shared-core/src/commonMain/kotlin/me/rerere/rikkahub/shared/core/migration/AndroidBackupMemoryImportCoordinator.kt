package me.rerere.rikkahub.shared.core.migration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.memory.MemoryFile
import me.rerere.rikkahub.shared.core.memory.MemoryFileStore
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile

/** Applies imported memory with a compensating restore if the related settings transaction fails. */
object AndroidBackupMemoryImportCoordinator {
    suspend fun apply(
        importedFiles: List<StoredMemoryFile>,
        memoryFileStore: MemoryFileStore,
        applySettings: suspend () -> AndroidBackupSettingsApplyResult,
    ): AndroidBackupSettingsApplyResult {
        if (importedFiles.isEmpty()) return applySettings()

        val normalized = mutableListOf<StoredMemoryFile>()
        val seen = mutableSetOf<Pair<String, String>>()
        for (file in importedFiles) {
            val path = MemoryFile.normalizePath(file.path)
                ?: return AndroidBackupSettingsApplyResult.Failed("Android backup contains an invalid memory file path.", false)
            if (file.assistantId.isBlank() || file.content.encodeToByteArray().size > MemoryFile.MAX_BYTES) {
                return AndroidBackupSettingsApplyResult.Failed("Android backup contains an invalid or oversized memory file.", false)
            }
            if (!seen.add(file.assistantId to path)) {
                return AndroidBackupSettingsApplyResult.Failed("Android backup contains duplicate memory file paths.", false)
            }
            normalized += file.copy(path = path)
        }

        val previous = try {
            memoryFileStore.readAll()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return AndroidBackupSettingsApplyResult.Failed("Memory storage could not be read; Android settings were not applied.", false)
        }
        val replacements = normalized.associateBy { it.assistantId to it.path }
        val merged = buildList {
            previous.filterNot { (it.assistantId to it.path) in replacements }.forEach(::add)
            addAll(normalized)
        }
        val wroteMemory = try {
            memoryFileStore.writeAll(merged)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { restore(memoryFileStore, previous) }
            throw cancelled
        } catch (_: Exception) {
            val rollbackFailed = withContext(NonCancellable) { !restore(memoryFileStore, previous) }
            return AndroidBackupSettingsApplyResult.Failed(
                "Memory storage could not save the Android backup; settings were not applied.",
                rollbackFailed,
            )
        }
        if (!wroteMemory) {
            return AndroidBackupSettingsApplyResult.Failed("Memory storage could not save the Android backup; settings were not applied.", false)
        }

        return try {
            when (val settings = applySettings()) {
                is AndroidBackupSettingsApplyResult.Applied -> settings.copy(
                    warnings = settings.warnings + "Imported ${normalized.size} memory files.",
                )
                is AndroidBackupSettingsApplyResult.Failed -> {
                    val memoryRollbackFailed = !restore(memoryFileStore, previous)
                    settings.copy(rollbackFailed = settings.rollbackFailed || memoryRollbackFailed)
                }
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { restore(memoryFileStore, previous) }
            throw cancelled
        } catch (_: Exception) {
            AndroidBackupSettingsApplyResult.Failed(
                issue = "Android settings could not be applied after memory import.",
                rollbackFailed = !restore(memoryFileStore, previous),
            )
        }
    }

    private suspend fun restore(store: MemoryFileStore, previous: List<StoredMemoryFile>): Boolean = try {
        store.writeAll(previous)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}
