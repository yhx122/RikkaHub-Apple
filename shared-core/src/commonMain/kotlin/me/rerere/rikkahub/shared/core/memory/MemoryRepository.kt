package me.rerere.rikkahub.shared.core.memory

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

sealed interface MemoryWriteResult {
    /** A null file means the write deleted the file. */
    data class Success(val file: MemoryFile?) : MemoryWriteResult

    /** Version mismatch; current is the latest content, or null when the path does not exist. */
    data class Conflict(val current: MemoryFile?) : MemoryWriteResult

    data class Rejected(val reason: String) : MemoryWriteResult
}

/** Versioned, path-safe Markdown memory catalog backed by an atomic platform snapshot store. */
class MemoryRepository(
    private val store: MemoryFileStore,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    companion object {
        const val GLOBAL_MEMORY_ID = "__global__"
        const val NEW_FILE_VERSION = "new"
    }

    private val writeLock = Mutex()

    fun getFilesFlow(assistantId: String): Flow<List<MemoryFile>> = store.observeAll().map { files ->
        files.filter { it.assistantId == assistantId }.map(StoredMemoryFile::toMemoryFile).sortedBy(MemoryFile::path)
    }

    suspend fun getFiles(assistantId: String): List<MemoryFile> = store.readAll()
        .filter { it.assistantId == assistantId }
        .map(StoredMemoryFile::toMemoryFile)
        .sortedBy(MemoryFile::path)

    suspend fun getFile(assistantId: String, path: String): MemoryFile? {
        val normalized = MemoryFile.normalizePath(path) ?: return null
        return store.readAll().firstOrNull { it.assistantId == assistantId && it.path == normalized }?.toMemoryFile()
    }

    suspend fun writeFile(
        assistantId: String,
        path: String,
        content: String,
        ifVersion: String? = null,
    ): MemoryWriteResult = update(assistantId, path, ifVersion, allowCreate = true) { Edit.Content(content) }

    suspend fun replaceInFile(
        assistantId: String,
        path: String,
        oldStr: String,
        newStr: String,
        ifVersion: String?,
    ): MemoryWriteResult = update(assistantId, path, ifVersion) { current ->
        if (oldStr.isEmpty()) return@update Edit.Reject("old_str must not be empty.")
        val index = current.indexOf(oldStr)
        when {
            index < 0 -> Edit.Reject("old_str was not found in $path.")
            current.indexOf(oldStr, index + 1) >= 0 ->
                Edit.Reject("old_str matches more than one place in $path; include more surrounding text to make it unique.")
            else -> Edit.Content(current.replaceAt(index, oldStr.length, newStr))
        }
    }

    suspend fun appendToFile(
        assistantId: String,
        path: String,
        line: String,
        ifVersion: String?,
    ): MemoryWriteResult = update(assistantId, path, ifVersion) { current ->
        val separator = if (current.isEmpty() || current.endsWith('\n')) "" else "\n"
        Edit.Content(current + separator + line.trimEnd('\n', '\r') + "\n")
    }

    suspend fun deleteFile(
        assistantId: String,
        path: String,
        ifVersion: String? = null,
    ): MemoryWriteResult = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return invalidPath(path)
        val snapshot = store.readAll()
        val currentRecord = snapshot.firstOrNull { it.assistantId == assistantId && it.path == normalized }
        val current = currentRecord?.toMemoryFile()
        if (current == null || (ifVersion != null && ifVersion != current.version)) return MemoryWriteResult.Conflict(current)
        val next = snapshot.filterNot { it.assistantId == assistantId && it.path == normalized }
        if (!store.writeAll(next)) return MemoryWriteResult.Rejected("Memory storage could not save this change. Try again.")
        MemoryWriteResult.Success(null)
    }

    suspend fun deleteFilesOfAssistant(assistantId: String): Boolean = writeLock.withLock {
        val snapshot = store.readAll()
        store.writeAll(snapshot.filterNot { it.assistantId == assistantId })
    }

    suspend fun copyFiles(fromAssistantId: String, toAssistantId: String): Boolean = writeLock.withLock {
        val snapshot = store.readAll()
        val files = snapshot.filter { it.assistantId == fromAssistantId }
        if (files.isEmpty()) return@withLock true
        val copied = files.map { it.copy(assistantId = toAssistantId) }
        val copiedPaths = copied.mapTo(mutableSetOf()) { it.path }
        val next = snapshot.filterNot { it.assistantId == toAssistantId && it.path in copiedPaths } + copied
        store.writeAll(next)
    }

    private sealed interface Edit {
        data class Content(val content: String) : Edit
        data class Reject(val reason: String) : Edit
    }

    private suspend fun update(
        assistantId: String,
        path: String,
        ifVersion: String?,
        allowCreate: Boolean = false,
        edit: (current: String) -> Edit,
    ): MemoryWriteResult = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return invalidPath(path)
        val snapshot = store.readAll()
        val currentRecord = snapshot.firstOrNull { it.assistantId == assistantId && it.path == normalized }
        val current = currentRecord?.toMemoryFile()
        val versionMatches = when (ifVersion) {
            null -> current != null || allowCreate
            NEW_FILE_VERSION -> current == null && allowCreate
            else -> current?.version == ifVersion
        }
        if (!versionMatches) return MemoryWriteResult.Conflict(current)

        val content = when (val result = edit(current?.content.orEmpty())) {
            is Edit.Reject -> return MemoryWriteResult.Rejected(result.reason)
            is Edit.Content -> result.content
        }
        val size = content.encodeToByteArray().size
        val oldSize = current?.content?.encodeToByteArray()?.size ?: 0
        if (size > MemoryFile.MAX_BYTES && size > oldSize) {
            return MemoryWriteResult.Rejected(
                "$normalized would exceed the ${MemoryFile.MAX_BYTES / 1024}KB limit. " +
                    "Merge duplicates and drop outdated details instead of adding more.",
            )
        }
        val record = StoredMemoryFile(assistantId, normalized, content, nowMillis())
        val next = snapshot.filterNot { it.assistantId == assistantId && it.path == normalized } + record
        if (!store.writeAll(next)) return MemoryWriteResult.Rejected("Memory storage could not save this change. Try again.")
        MemoryWriteResult.Success(record.toMemoryFile())
    }

    private fun invalidPath(path: String) = MemoryWriteResult.Rejected(
        "Invalid path \"$path\". Use an absolute path ending in .md, e.g. /topics/food.md.",
    )
}

private fun StoredMemoryFile.toMemoryFile() = MemoryFile(path, content, updatedAt)

private fun String.replaceAt(index: Int, length: Int, replacement: String): String {
    var start = index
    var end = index + length
    if (replacement.isEmpty()) {
        val atLineStart = start == 0 || this[start - 1] == '\n'
        val atLineEnd = end == this.length || this[end] == '\n'
        if (atLineStart && atLineEnd) {
            if (end < this.length) end++ else if (start > 0) start--
        }
    }
    return substring(0, start) + replacement + substring(end)
}
