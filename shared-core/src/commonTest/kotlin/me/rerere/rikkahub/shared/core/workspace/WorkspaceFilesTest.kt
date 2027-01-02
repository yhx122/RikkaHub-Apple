package me.rerere.rikkahub.shared.core.workspace

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.ToolExecutionPlan
import me.rerere.rikkahub.shared.core.tools.ToolExecutionResult
import kotlinx.coroutines.test.runTest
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
    }

    @Test
    fun registryExposesBoundedReadListAndApprovalGatedWrite() = runTest {
        var written: Pair<String, String>? = null
        val store = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = (0..WorkspaceFileTools.MAX_ENTRIES).map {
                WorkspaceFileEntry("f$it", "f$it", false, 3)
            }
            override suspend fun readText(relativePath: String, maxChars: Int) = "x".repeat(maxChars + 1)
            override suspend fun writeText(relativePath: String, content: String) { written = relativePath to content }
        }
        val registry = FunctionToolRegistry(WorkspaceFileTools.create(store))
        assertEquals(setOf(WorkspaceFileTools.LIST, WorkspaceFileTools.READ, WorkspaceFileTools.WRITE), registry.definitions.map { it.name }.toSet())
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
    }
}
