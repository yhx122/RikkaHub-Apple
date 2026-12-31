package me.rerere.rikkahub.shared.core.memory

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MemoryFunctionToolsTest {
    @Test
    fun writeReadAppendReplaceDeletePreserveVersionedRepositorySemantics() = runTest {
        val repository = MemoryRepository(TestMemoryFileStore(), nowMillis = { 1234L })
        val tools = buildMemoryFunctionTools(repository, "assistant-a").associateBy { it.definition.name }

        val created = tools.getValue(MemoryFunctionToolNames.WRITE).execute(
            args("path" to "/topics/food.md", "content" to "first", "if_version" to "new"),
        )
        val version1 = created.getValue("version").toString().trim('"')
        assertEquals("/topics/food.md", created.getValue("path").toString().trim('"'))

        val read = tools.getValue(MemoryFunctionToolNames.READ).execute(args("path" to listOf("/topics/food.md")))
        val readFile = read.getValue("files").toString()
        assertTrueContains(readFile, "first")
        assertTrueContains(readFile, version1)

        val appended = tools.getValue(MemoryFunctionToolNames.APPEND).execute(
            args("path" to "/topics/food.md", "content" to "second", "if_version" to version1),
        )
        val version2 = appended.getValue("version").toString().trim('"')
        val replaced = tools.getValue(MemoryFunctionToolNames.STR_REPLACE).execute(
            args("path" to "/topics/food.md", "old_str" to "first", "new_str" to "primary", "if_version" to version2),
        )
        val version3 = replaced.getValue("version").toString().trim('"')
        val listed = tools.getValue(MemoryFunctionToolNames.LIST).execute(args("path_prefix" to "/topics/"))
        assertTrueContains(listed.toString(), "food.md")
        assertTrueContains(listed.toString(), "1234")

        val deleted = tools.getValue(MemoryFunctionToolNames.DELETE).execute(
            args("path" to "/topics/food.md", "if_version" to version3),
        )
        assertEquals("true", deleted.getValue("deleted").toString())
        assertNull(repository.getFile("assistant-a", "/topics/food.md"))
    }

    @Test
    fun staleWriteReturnsLatestVersionAndContentForConflictRecovery() = runTest {
        val repository = MemoryRepository(TestMemoryFileStore())
        val file = repository.writeFile("assistant-a", "/people/mom.md", "likes tea", "new")
        val version = (file as MemoryWriteResult.Success).file!!.version
        repository.writeFile("assistant-a", "/people/mom.md", "likes coffee", version)
        val tools = buildMemoryFunctionTools(repository, "assistant-a").associateBy { it.definition.name }

        val conflict = tools.getValue(MemoryFunctionToolNames.WRITE).execute(
            args("path" to "/people/mom.md", "content" to "likes juice", "if_version" to version),
        )
        assertTrueContains(conflict.toString(), "current_version")
        assertTrueContains(conflict.toString(), "likes coffee")
        assertFalse(conflict.containsKey("version"))
    }

    @Test
    fun sensitiveContentGuardMatchesOnlyUpstreamIdSsnAndLuhnCardRules() = runTest {
        assertEquals("an ID number", findForbiddenMemoryContent("ID: 11010519491231002X"))
        assertEquals("a social security number", findForbiddenMemoryContent("SSN 123-45-6789"))
        assertEquals("a bank card number", findForbiddenMemoryContent("card 4111 1111 1111 1111"))
        assertNull(findForbiddenMemoryContent("Phone +86 138 0013 8000, order 2026100812345678"))
        assertNull(findForbiddenMemoryContent("Born 1990-05-17, moved in 2021"))
    }

    @Test
    fun writeToolsRejectSensitiveContentWithoutChangingMemory() = runTest {
        val repository = MemoryRepository(TestMemoryFileStore())
        val tools = buildMemoryFunctionTools(repository, "assistant-a").associateBy { it.definition.name }
        val result = tools.getValue(MemoryFunctionToolNames.WRITE).execute(
            args("path" to "/profile.md", "content" to "SSN 123-45-6789", "if_version" to "new"),
        )

        assertTrueContains(result.toString(), "social security number")
        assertNull(repository.getFile("assistant-a", "/profile.md"))
    }
}

private class TestMemoryFileStore : MemoryFileStore {
    private val state = MutableStateFlow<List<StoredMemoryFile>>(emptyList())

    override suspend fun readAll(): List<StoredMemoryFile> = state.value

    override suspend fun writeAll(files: List<StoredMemoryFile>): Boolean {
        state.value = files
        return true
    }

    override fun observeAll(): Flow<List<StoredMemoryFile>> = state
}

private fun args(vararg entries: Pair<String, Any>): JsonObject = buildJsonObject {
    entries.forEach { (key, value) ->
        when (value) {
            is String -> put(key, value)
            is List<*> -> put(key, kotlinx.serialization.json.buildJsonArray {
                value.filterIsInstance<String>().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
            else -> error("Unsupported test JSON value")
        }
    }
}

private fun assertTrueContains(value: String, expected: String) {
    kotlin.test.assertTrue(value.contains(expected), "Expected <$value> to contain <$expected>")
}
