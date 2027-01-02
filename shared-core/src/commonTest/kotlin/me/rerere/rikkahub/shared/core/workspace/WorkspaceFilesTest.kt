package me.rerere.rikkahub.shared.core.workspace

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
    fun registryExposesOnlyReadAndListWithBoundedResults() = kotlinx.coroutines.test.runTest {
        val store = object : WorkspaceFileStore {
            override suspend fun list(relativeDirectory: String) = (0..WorkspaceFileTools.MAX_ENTRIES).map {
                WorkspaceFileEntry("f$it", "f$it", false, 3)
            }
            override suspend fun readText(relativePath: String, maxChars: Int) = "x".repeat(maxChars + 1)
        }
        val registry = me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry(WorkspaceFileTools.create(store))
        assertEquals(setOf(WorkspaceFileTools.LIST, WorkspaceFileTools.READ), registry.definitions.map { it.name }.toSet())
        val listed = registry.execute(me.rerere.rikkahub.shared.core.chat.ChatPart.Tool("1", WorkspaceFileTools.LIST, "{\"path\":\"\"}"))
        assertTrue(listed is me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Success)
        assertTrue((listed as me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Success).outputJson.contains("\"truncated\":true"))
        val read = registry.execute(me.rerere.rikkahub.shared.core.chat.ChatPart.Tool("2", WorkspaceFileTools.READ, "{\"path\":\"../escape\"}"))
        assertTrue(read is me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Success)
        assertTrue((read as me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Success).outputJson.contains("invalid_path"))
        val validRead = registry.execute(me.rerere.rikkahub.shared.core.chat.ChatPart.Tool("3", WorkspaceFileTools.READ, "{\"path\":\"note.txt\"}"))
        assertTrue(validRead is me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Success)
        assertTrue((validRead as me.rerere.rikkahub.shared.core.tools.ToolExecutionResult.Success).outputJson.contains("\"truncated\":true"))
    }
}
