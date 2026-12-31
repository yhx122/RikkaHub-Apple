package me.rerere.rikkahub.shared.core.memory

import kotlinx.coroutines.flow.Flow

/** Platform-neutral persisted row. Platforms own its durable representation. */
data class StoredMemoryFile(
    val assistantId: String,
    val path: String,
    val content: String = "",
    val updatedAt: Long = 0,
)

/** Whole-catalog store boundary; successful writes replace and publish the snapshot atomically. */
interface MemoryFileStore {
    suspend fun readAll(): List<StoredMemoryFile>

    /** Returns false without replacing/publishing the current snapshot when persistence fails. */
    suspend fun writeAll(files: List<StoredMemoryFile>): Boolean

    /** Emits the current snapshot and each successfully persisted replacement. */
    fun observeAll(): Flow<List<StoredMemoryFile>>
}
