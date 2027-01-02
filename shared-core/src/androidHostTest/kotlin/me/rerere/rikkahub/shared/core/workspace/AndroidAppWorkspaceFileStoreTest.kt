package me.rerere.rikkahub.shared.core.workspace

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class AndroidAppWorkspaceFileStoreTest {
    @Test
    fun listsAndReadsOnlyFilesUnderPrivateWorkspace() = runTest {
        val appFiles = Files.createTempDirectory("workspace-adapter-test").toFile()
        try {
            val store = AndroidAppWorkspaceFileStore(appFiles, "assistant-1")
            val workspace = appFiles.resolve("Workspace/assistant-1")
            workspace.resolve("notes").mkdirs()
            workspace.resolve("notes/readme.txt").writeText("hello workspace")

            assertEquals("hello workspace", store.readText("notes/readme.txt"))
            val entry = store.list("notes").single()
            assertEquals("readme.txt", entry.name)
            assertEquals("notes/readme.txt", entry.path)
            assertFalse(entry.directory)
            store.writeText("notes/readme.txt", "updated")
            assertEquals("updated", store.readText("notes/readme.txt"))
        } finally {
            appFiles.deleteRecursively()
        }
    }

    @Test
    fun refusesSymlinkTraversalAndOmitsSymlinkEntries() = runTest {
        val appFiles = Files.createTempDirectory("workspace-symlink-test").toFile()
        val outside = Files.createTempDirectory("workspace-outside-test").toFile()
        try {
            val store = AndroidAppWorkspaceFileStore(appFiles, "assistant-1")
            val workspace = appFiles.resolve("Workspace/assistant-1").toPath()
            outside.resolve("secret.txt").writeText("outside")
            try {
                Files.createSymbolicLink(workspace.resolve("escape"), outside.toPath())
            } catch (_: Exception) {
                // Some Windows hosts disable symlink creation without developer mode/admin rights.
                return@runTest
            }

            assertFails { store.readText("escape/secret.txt") }
            assertTrue(store.list("").none { it.name == "escape" })
        } finally {
            appFiles.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun createsOnlyNewFilesInsideExistingDirectories() = runTest {
        val appFiles = Files.createTempDirectory("workspace-create-test").toFile()
        try {
            val store = AndroidAppWorkspaceFileStore(appFiles, "assistant-1")
            appFiles.resolve("Workspace/assistant-1/docs").mkdirs()

            store.createTextFile("docs/new.md")
            assertEquals("", store.readText("docs/new.md"))
            assertFails { store.createTextFile("docs/new.md") }
            assertFails { store.createTextFile("missing/new.md") }
            assertFails { store.createTextFile("../outside.txt") }
        } finally {
            appFiles.deleteRecursively()
        }
    }

    @Test
    fun createsOnlyNewDirectoriesInsideExistingDirectories() = runTest {
        val appFiles = Files.createTempDirectory("workspace-create-dir-test").toFile()
        try {
            val store = AndroidAppWorkspaceFileStore(appFiles, "assistant-1")
            appFiles.resolve("Workspace/assistant-1/docs").mkdirs()

            store.createDirectory("docs/drafts")
            assertTrue(appFiles.resolve("Workspace/assistant-1/docs/drafts").isDirectory)
            assertFails { store.createDirectory("docs/drafts") }
            assertFails { store.createDirectory("missing/drafts") }
            assertFails { store.createDirectory("../outside") }
        } finally {
            appFiles.deleteRecursively()
        }
    }
}
