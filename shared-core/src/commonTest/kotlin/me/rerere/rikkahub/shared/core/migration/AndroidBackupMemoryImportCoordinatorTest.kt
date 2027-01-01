package me.rerere.rikkahub.shared.core.migration

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.memory.MemoryFileStore
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile

class AndroidBackupMemoryImportCoordinatorTest {
    @Test
    fun importMergesMemoryByAssistantAndPathWithoutReplacingUnrelatedFiles() = runTest {
        val store = TestMemoryFileStore(listOf(
            StoredMemoryFile("a", "/profile.md", "old", 1),
            StoredMemoryFile("a", "/keep.md", "keep", 2),
            StoredMemoryFile("b", "/profile.md", "other assistant", 3),
        ))
        var settingsApplied = false

        val result = AndroidBackupMemoryImportCoordinator.apply(
            importedFiles = listOf(StoredMemoryFile("a", "profile.md", "imported", 10)),
            memoryFileStore = store,
            applySettings = {
                settingsApplied = true
                AndroidBackupSettingsApplyResult.Applied(1, 0, 0)
            },
        )

        assertIs<AndroidBackupSettingsApplyResult.Applied>(result)
        assertTrue(settingsApplied)
        assertEquals(
            listOf(
                StoredMemoryFile("a", "/keep.md", "keep", 2),
                StoredMemoryFile("b", "/profile.md", "other assistant", 3),
                StoredMemoryFile("a", "/profile.md", "imported", 10),
            ),
            store.readAll(),
        )
    }

    @Test
    fun settingsFailureCompensatesMemorySnapshot() = runTest {
        val previous = listOf(StoredMemoryFile("a", "/profile.md", "old", 1))
        val store = TestMemoryFileStore(previous)

        val result = AndroidBackupMemoryImportCoordinator.apply(
            importedFiles = listOf(StoredMemoryFile("a", "/profile.md", "imported", 10)),
            memoryFileStore = store,
            applySettings = { AndroidBackupSettingsApplyResult.Failed("settings failed", false) },
        )

        assertEquals(AndroidBackupSettingsApplyResult.Failed("settings failed", false), result)
        assertEquals(previous, store.readAll())
    }

    @Test
    fun failedMemoryCompensationIsReported() = runTest {
        val store = TestMemoryFileStore(
            initial = listOf(StoredMemoryFile("a", "/profile.md", "old", 1)),
            failWriteNumber = 2,
        )

        val result = AndroidBackupMemoryImportCoordinator.apply(
            importedFiles = listOf(StoredMemoryFile("a", "/profile.md", "imported", 10)),
            memoryFileStore = store,
            applySettings = { AndroidBackupSettingsApplyResult.Failed("settings failed", false) },
        )

        assertEquals(AndroidBackupSettingsApplyResult.Failed("settings failed", true), result)
    }

    @Test
    fun invalidMemoryRowsDoNotWriteOrApplySettings() = runTest {
        val store = TestMemoryFileStore(emptyList())
        var settingsApplied = false

        val result = AndroidBackupMemoryImportCoordinator.apply(
            importedFiles = listOf(StoredMemoryFile("a", "/../escape.md", "bad", 10)),
            memoryFileStore = store,
            applySettings = {
                settingsApplied = true
                AndroidBackupSettingsApplyResult.Applied(0, 0, 0)
            },
        )

        assertIs<AndroidBackupSettingsApplyResult.Failed>(result)
        assertEquals(false, settingsApplied)
        assertEquals(0, store.writeCount)
    }

    private class TestMemoryFileStore(
        initial: List<StoredMemoryFile>,
        private val failWriteNumber: Int? = null,
    ) : MemoryFileStore {
        private val state = MutableStateFlow(initial)
        var writeCount = 0
            private set

        override suspend fun readAll(): List<StoredMemoryFile> = state.value.toList()

        override suspend fun writeAll(files: List<StoredMemoryFile>): Boolean {
            writeCount++
            if (writeCount == failWriteNumber) return false
            state.value = files.toList()
            return true
        }

        override fun observeAll(): Flow<List<StoredMemoryFile>> = state.map { it.toList() }
    }
}
