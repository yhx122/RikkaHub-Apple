package me.rerere.rikkahub.shared.core.workspace

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.ToolExecutionPlan
import me.rerere.rikkahub.shared.core.tools.ToolExecutionResult
import kotlinx.coroutines.test.runTest
import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceFilesTest {
    @Test
    fun relativePathValidationRejectsTraversalAndAbsolutePaths() {
        listOf("../secret", "a/../b", "/etc/passwd", "C:/secret", "a\\b", "./x", "a//b", "bad\u0000name").forEach {
            assertFalse(WorkspaceFileTools.isSafeRelativePath(it), it)
        }
        assertTrue(WorkspaceFileTools.isSafeRelativePath(""))
        assertTrue(WorkspaceFileTools.isSafeRelativePath("docs/readme.md"))
        assertTrue(WorkspaceFileTools.isSafeFileName("renamed.md"))
        listOf("", ".", "..", "nested/name.md", "nested\\name.md", "C:note.md", "bad\u0000name").forEach {
            assertFalse(WorkspaceFileTools.isSafeFileName(it), it)
        }
    }

    @Test
    fun registryExposesBoundedReadListAndApprovalGatedWrite() = runTest {
        var written: Pair<String, String>? = null
        val created = mutableListOf<String>()
        val createdDirectories = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        val renamed = mutableListOf<Pair<String, String>>()
        val moved = mutableListOf<Pair<String, String>>()
        val store = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = (0..WorkspaceFileTools.MAX_ENTRIES).map {
                WorkspaceFileEntry("f$it", "f$it", false, 3)
            }
            override suspend fun readText(relativePath: String, maxChars: Int) = "x".repeat(maxChars + 1)
            override suspend fun writeText(relativePath: String, content: String) { written = relativePath to content }
            override suspend fun createTextFile(relativePath: String) { created += relativePath }
            override suspend fun createDirectory(relativePath: String) { createdDirectories += relativePath }
            override suspend fun deleteTextFile(relativePath: String) { deleted += relativePath }
            override suspend fun renameTextFile(relativePath: String, newName: String) { renamed += relativePath to newName }
            override suspend fun moveTextFile(relativePath: String, targetDirectory: String) { moved += relativePath to targetDirectory }
        }
        val registry = FunctionToolRegistry(WorkspaceFileTools.create(store))
        assertEquals(setOf(WorkspaceFileTools.LIST, WorkspaceFileTools.READ, WorkspaceFileTools.WRITE, WorkspaceFileTools.CREATE, WorkspaceFileTools.CREATE_DIRECTORY, WorkspaceFileTools.DELETE, WorkspaceFileTools.RENAME, WorkspaceFileTools.MOVE, WorkspaceFileTools.SEARCH), registry.definitions.map { it.name }.toSet())
        val listed = registry.execute(ChatPart.Tool("1", WorkspaceFileTools.LIST, "{\"path\":\"\"}"))
        assertTrue(listed is ToolExecutionResult.Success)
        assertTrue((listed as ToolExecutionResult.Success).outputJson.contains("\"truncated\":true"))
        val read = registry.execute(ChatPart.Tool("2", WorkspaceFileTools.READ, "{\"path\":\"../escape\"}"))
        assertTrue(read is ToolExecutionResult.Success)
        assertTrue((read as ToolExecutionResult.Success).outputJson.contains("invalid_path"))
        val validRead = registry.execute(ChatPart.Tool("3", WorkspaceFileTools.READ, "{\"path\":\"note.txt\"}"))
        assertTrue(validRead is ToolExecutionResult.Success)
        assertTrue((validRead as ToolExecutionResult.Success).outputJson.contains("\"truncated\":true"))

        val writePlan = registry.prepare(ChatPart.Tool("4", WorkspaceFileTools.WRITE, "{\"path\":\"notes.txt\",\"content\":\"saved\"}"))
        assertTrue(writePlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(writePlan) is ToolExecutionResult.AwaitingApproval)
        assertEquals(null, written)
        assertTrue(registry.execute(writePlan, approved = false) is ToolExecutionResult.Rejected)
        assertEquals(null, written)
        val result = registry.execute(writePlan, approved = true)
        assertTrue(result is ToolExecutionResult.Success)
        assertEquals("notes.txt" to "saved", written)
        val createPlan = registry.prepare(ChatPart.Tool("5", WorkspaceFileTools.CREATE, "{\"path\":\"notes/new.md\"}"))
        assertTrue(createPlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(createPlan, approved = false) is ToolExecutionResult.Rejected)
        assertTrue(created.isEmpty())
        assertTrue(registry.execute(createPlan, approved = true) is ToolExecutionResult.Success)
        assertEquals(listOf("notes/new.md"), created)
        val directoryPlan = registry.prepare(ChatPart.Tool("6", WorkspaceFileTools.CREATE_DIRECTORY, "{\"path\":\"notes/drafts\"}"))
        assertTrue(directoryPlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(directoryPlan, approved = false) is ToolExecutionResult.Rejected)
        assertTrue(createdDirectories.isEmpty())
        assertTrue(registry.execute(directoryPlan, approved = true) is ToolExecutionResult.Success)
        assertEquals(listOf("notes/drafts"), createdDirectories)
        val deletePlan = registry.prepare(ChatPart.Tool("7", WorkspaceFileTools.DELETE, "{\"path\":\"notes/old.md\"}"))
        assertTrue(deletePlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(deletePlan) is ToolExecutionResult.AwaitingApproval)
        assertTrue(registry.execute(deletePlan, approved = false) is ToolExecutionResult.Rejected)
        assertTrue(deleted.isEmpty())
        assertTrue(registry.execute(deletePlan, approved = true) is ToolExecutionResult.Success)
        assertEquals(listOf("notes/old.md"), deleted)
        val renamePlan = registry.prepare(ChatPart.Tool("8", WorkspaceFileTools.RENAME, "{\"path\":\"notes/old.md\",\"newName\":\"renamed.md\"}"))
        assertTrue(renamePlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(renamePlan) is ToolExecutionResult.AwaitingApproval)
        assertTrue(registry.execute(renamePlan, approved = false) is ToolExecutionResult.Rejected)
        assertTrue(renamed.isEmpty())
        assertTrue(registry.execute(renamePlan, approved = true) is ToolExecutionResult.Success)
        assertEquals(listOf("notes/old.md" to "renamed.md"), renamed)
        val invalidRenamePlan = registry.prepare(ChatPart.Tool("9", WorkspaceFileTools.RENAME, "{\"path\":\"notes/old.md\",\"newName\":\"../escape\"}"))
        val invalidRename = registry.execute(invalidRenamePlan, approved = true)
        assertTrue(invalidRename is ToolExecutionResult.Success)
        assertTrue((invalidRename as ToolExecutionResult.Success).outputJson.contains("invalid_name"))
        assertTrue(renamed.size == 1)
        val movePlan = registry.prepare(ChatPart.Tool("10", WorkspaceFileTools.MOVE, """{"path":"notes/old.md","targetDirectory":"archive"}"""))
        assertTrue(movePlan is ToolExecutionPlan.RequiresApproval)
        assertTrue(registry.execute(movePlan) is ToolExecutionResult.AwaitingApproval)
        assertTrue(registry.execute(movePlan, approved = false) is ToolExecutionResult.Rejected)
        assertTrue(moved.isEmpty())
        assertTrue(registry.execute(movePlan, approved = true) is ToolExecutionResult.Success)
        assertEquals(listOf("notes/old.md" to "archive"), moved)
        val invalidMove = registry.execute(
            registry.prepare(ChatPart.Tool("11", WorkspaceFileTools.MOVE, """{"path":"notes/old.md","targetDirectory":"../outside"}""")),
            approved = true,
        ) as ToolExecutionResult.Success
        assertTrue(invalidMove.outputJson.contains("invalid_directory"))
        assertEquals(1, moved.size)
    }

    @Test
    fun searchFindsLiteralTextRecursivelyAndReturnsBoundedLineSnippets() = runTest {
        val store = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = when (relativeDirectory) {
                "" -> listOf(WorkspaceFileEntry("docs", "docs", true, 0))
                "docs" -> listOf(WorkspaceFileEntry("readme.md", "docs/readme.md", false, 80))
                else -> emptyList()
            }

            override suspend fun readText(relativePath: String, maxChars: Int) =
                "first line\nPineapple is here\nthird line"

            override suspend fun writeText(relativePath: String, content: String) = Unit
            override suspend fun createTextFile(relativePath: String) = Unit
            override suspend fun createDirectory(relativePath: String) = Unit
            override suspend fun deleteTextFile(relativePath: String) = Unit
            override suspend fun renameTextFile(relativePath: String, newName: String) = Unit
            override suspend fun moveTextFile(relativePath: String, targetDirectory: String) = Unit
        }
        val registry = FunctionToolRegistry(WorkspaceFileTools.create(store))
        val result = registry.execute(
            ChatPart.Tool("search", WorkspaceFileTools.SEARCH, """{"query":"PINEAPPLE"}"""),
        ) as ToolExecutionResult.Success

        assertTrue(result.outputJson.contains("docs/readme.md"))
        assertTrue(result.outputJson.contains("\"line\":2"))
        assertTrue(result.outputJson.contains("Pineapple is here"))
        assertTrue(result.outputJson.contains("\"filesScanned\":1"))
        assertTrue(result.outputJson.contains("\"truncated\":false"))
    }

    @Test
    fun searchRejectsUnsafePathsAndBoundsTheNumberOfScannedFiles() = runTest {
        var reads = 0
        val store = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = (0..WorkspaceFileTools.MAX_SEARCH_FILES).map {
                WorkspaceFileEntry("f$it.txt", "f$it.txt", false, 8)
            }

            override suspend fun readText(relativePath: String, maxChars: Int): String {
                reads++
                return "no match"
            }

            override suspend fun writeText(relativePath: String, content: String) = Unit
            override suspend fun createTextFile(relativePath: String) = Unit
            override suspend fun createDirectory(relativePath: String) = Unit
            override suspend fun deleteTextFile(relativePath: String) = Unit
            override suspend fun renameTextFile(relativePath: String, newName: String) = Unit
            override suspend fun moveTextFile(relativePath: String, targetDirectory: String) = Unit
        }
        val registry = FunctionToolRegistry(WorkspaceFileTools.create(store))
        val invalid = registry.execute(
            ChatPart.Tool("bad-path", WorkspaceFileTools.SEARCH, """{"path":"../escape","query":"x"}"""),
        ) as ToolExecutionResult.Success
        assertTrue(invalid.outputJson.contains("invalid_path"))

        val bounded = registry.execute(
            ChatPart.Tool("bounded", WorkspaceFileTools.SEARCH, """{"query":"missing"}"""),
        ) as ToolExecutionResult.Success
        assertEquals(WorkspaceFileTools.MAX_SEARCH_FILES, reads)
        assertTrue(bounded.outputJson.contains("\"truncated\":true"))
    }

    @Test
    fun reusableSearchApiReturnsTypedBoundedMatchesAndPropagatesStoreFailures() = runTest {
        var reads = 0
        val store = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = when (relativeDirectory) {
                "" -> listOf(
                    WorkspaceFileEntry("docs", "docs", true, 0),
                    WorkspaceFileEntry("unsafe", "../outside.txt", false, 12),
                )
                "docs" -> (0..WorkspaceFileTools.MAX_SEARCH_FILES).map {
                    WorkspaceFileEntry("file-$it.txt", "docs/file-$it.txt", false, 20)
                }
                else -> emptyList()
            }

            override suspend fun readText(relativePath: String, maxChars: Int): String {
                reads++
                if (relativePath == "docs/file-0.txt") return "first\nNeedle in a long line ${"x".repeat(300)}"
                return "no match"
            }

            override suspend fun writeText(relativePath: String, content: String) = Unit
            override suspend fun createTextFile(relativePath: String) = Unit
            override suspend fun createDirectory(relativePath: String) = Unit
            override suspend fun deleteTextFile(relativePath: String) = Unit
            override suspend fun renameTextFile(relativePath: String, newName: String) = Unit
            override suspend fun moveTextFile(relativePath: String, targetDirectory: String) = Unit
        }

        assertFailsWith<IllegalArgumentException> { WorkspaceFileTools.search(store, "../outside", "needle") }
        assertFailsWith<IllegalArgumentException> { WorkspaceFileTools.search(store, "", " ") }

        val result = WorkspaceFileTools.search(store, "", "NEEDLE")
        assertEquals(WorkspaceFileTools.MAX_SEARCH_FILES, result.filesScanned)
        assertEquals(WorkspaceFileTools.MAX_SEARCH_FILES, reads)
        assertTrue(result.truncated)
        assertEquals(1, result.matches.size)
        assertEquals("docs/file-0.txt", result.matches.single().path)
        assertEquals(2, result.matches.single().line)
        assertTrue(result.matches.first().snippet.length <= 242)

        val failingStore = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = listOf(WorkspaceFileEntry("bad.txt", "bad.txt", false, 0))
            override suspend fun readText(relativePath: String, maxChars: Int): String = error("disk unavailable")
            override suspend fun writeText(relativePath: String, content: String) = Unit
            override suspend fun createTextFile(relativePath: String) = Unit
            override suspend fun createDirectory(relativePath: String) = Unit
            override suspend fun deleteTextFile(relativePath: String) = Unit
            override suspend fun renameTextFile(relativePath: String, newName: String) = Unit
            override suspend fun moveTextFile(relativePath: String, targetDirectory: String) = Unit
        }
        assertFailsWith<IllegalStateException> { WorkspaceFileTools.search(failingStore, "", "needle") }
    }
}
