package me.rerere.rikkahub.shared.core.memory

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryRepositoryTest {
    private val store = MemoryMemoryFileStore()
    private val repository = MemoryRepository(store) { 42L }
    private val assistant = "assistant"

    private suspend fun create(path: String, content: String): MemoryFile =
        assertIs<MemoryWriteResult.Success>(repository.writeFile(assistant, path, content, MemoryRepository.NEW_FILE_VERSION)).file!!

    @Test
    fun optimisticVersionsPreventOverwriteAndAllowFreshRetry() = runTest {
        val original = create("/topics/food.md", "- [stated] Likes noodles\n")
        assertEquals(original.version, repository.getFile(assistant, "topics/food.md")?.version)
        assertEquals(MemoryWriteResult.Conflict(original), repository.writeFile(assistant, original.path, "other", "new"))

        val updated = assertIs<MemoryWriteResult.Success>(repository.appendToFile(
            assistant, original.path, "- [stated] Likes tea", original.version,
        )).file!!
        assertIs<MemoryWriteResult.Conflict>(repository.appendToFile(assistant, original.path, "stale", original.version))
        assertEquals("- [stated] Likes noodles\n- [stated] Likes tea\n", updated.content)
        assertEquals(42L, updated.updatedAt)
    }

    @Test
    fun rejectsUnsafePathsAndDuplicateOrMissingReplacementText() = runTest {
        val invalidPaths = listOf("/topics/../profile.md", "/topics/.hidden.md", "/topics\\food.md", "/topics/food.txt", "/topics//food.md")
        invalidPaths.forEach { path -> assertIs<MemoryWriteResult.Rejected>(repository.writeFile(assistant, path, "x")) }
        val file = create("/topics/food.md", "tea\ntea\n")
        assertIs<MemoryWriteResult.Rejected>(repository.replaceInFile(assistant, file.path, "tea", "coffee", file.version))
        assertIs<MemoryWriteResult.Rejected>(repository.replaceInFile(assistant, file.path, "milk", "coffee", file.version))
        assertEquals(file.content, repository.getFile(assistant, file.path)?.content)
    }

    @Test
    fun appendsAndRemovesWholeLinesWithoutLeavingBlankRows() = runTest {
        val file = create("/topics/food.md", "- keep one\n- forget me\n- keep two")
        val removed = assertIs<MemoryWriteResult.Success>(repository.replaceInFile(
            assistant, file.path, "- forget me", "", file.version,
        )).file!!
        assertEquals("- keep one\n- keep two", removed.content)
        assertEquals("- keep one\n- keep two\n- final\n", assertIs<MemoryWriteResult.Success>(
            repository.appendToFile(assistant, file.path, "- final\n", removed.version),
        ).file?.content)
    }

    @Test
    fun enforcesMarkdownPathAndUtf8SizeLimitButAllowsLegacyFilesToShrink() = runTest {
        assertIs<MemoryWriteResult.Rejected>(repository.writeFile(assistant, "/topics/big.md", "x".repeat(MemoryFile.MAX_BYTES + 1)))
        val legacy = "x".repeat(MemoryFile.MAX_BYTES + 20)
        store.writeAll(listOf(StoredMemoryFile(assistant, "/profile.md", legacy, 1)))
        val file = repository.getFile(assistant, "/profile.md")!!
        assertIs<MemoryWriteResult.Rejected>(repository.appendToFile(assistant, file.path, "new", file.version))
        val shorterButStillLarge = legacy.drop(5)
        assertEquals(shorterButStillLarge, assertIs<MemoryWriteResult.Success>(
            repository.writeFile(assistant, file.path, shorterButStillLarge, file.version),
        ).file?.content)
        val unicode = "中".repeat(MemoryFile.MAX_BYTES / 3 + 1)
        assertIs<MemoryWriteResult.Rejected>(repository.writeFile(assistant, "/topics/unicode.md", unicode))
    }

    @Test
    fun frontmatterProvidesAliasesTitlesAndPreservesUnknownFieldsOnEdit() = runTest {
        val file = create(
            "/people/mom.md",
            "---\nname: mom\ntitle: \"Mother\"\ndescription: Family\naliases: [妈妈, mother]\nsource: imported\n---\n\n- [stated] Lives in Chengdu\n",
        )
        assertEquals("Family", file.description)
        assertEquals(listOf("妈妈", "mother"), file.aliases)
        assertEquals("Mother", file.title)
        assertEquals("Lives in Chengdu", file.displayBody.trim().removePrefix("- "))
        val edited = file.contentWith("Mom & family", "Closest family", listOf("mom"), file.editableBody)
        assertTrue(edited.contains("source: imported"))
        val reparsed = MemoryFile(file.path, edited, file.updatedAt)
        assertEquals("Mom & family", reparsed.title)
        assertEquals(listOf("mom"), reparsed.aliases)
        assertTrue(reparsed.body.contains("[stated] Lives in Chengdu"))
    }

    @Test
    fun malformedFrontmatterStaysVisibleInEditableBodyAndTitlesFallbackToPath() = runTest {
        val source = "---\nname: food\ntitle: \"broken\n---\ncontent"
        val file = create("/topics/frontend-tooling.md", source)
        assertEquals(source, file.editableBody)
        assertEquals("Frontend Tooling", file.title)
        assertEquals("/topics", file.directory)
    }

    @Test
    fun isolatesAssistantCatalogsSupportsCopyDeleteAndKeepsOriginalGroupingOrder() = runTest {
        create("/people/mom.md", "mom")
        create("/topics/food.md", "food")
        create("/areas/house-hunt.md", "house")
        create("/preferences.md", "preferences")
        create("/profile.md", "profile")
        create("/work/notes.md", "notes")
        assertTrue(repository.getFiles("other").isEmpty())
        assertTrue(repository.copyFiles(assistant, "other"))
        assertEquals(6, repository.getFiles("other").size)

        val groups = repository.getFiles(assistant).groupByDirectory()
        assertEquals(listOf("/", "/topics", "/areas", "/people", "/work"), groups.map { it.first })
        assertEquals(listOf("profile", "preferences"), groups.first().second.map(MemoryFile::name))
        assertEquals(MemoryWriteResult.Success(null), repository.deleteFile(assistant, "/people/mom.md"))
        assertTrue(repository.deleteFilesOfAssistant(assistant))
        assertTrue(repository.getFiles(assistant).isEmpty())
        assertEquals(6, repository.getFiles("other").size)
    }

    @Test
    fun failedSnapshotWriteDoesNotPublishOrChangeTheCurrentFile() = runTest {
        val file = create("/profile.md", "old")
        store.failWrites = true
        assertIs<MemoryWriteResult.Rejected>(repository.writeFile(assistant, file.path, "new", file.version))
        assertEquals("old", repository.getFile(assistant, file.path)?.content)
        assertFalse(store.snapshots.value.single().content == "new")
        assertNull(repository.getFile("another", file.path))
    }

    private class MemoryMemoryFileStore : MemoryFileStore {
        val snapshots = MutableStateFlow<List<StoredMemoryFile>>(emptyList())
        var failWrites = false

        override suspend fun readAll(): List<StoredMemoryFile> = snapshots.value.toList()
        override suspend fun writeAll(files: List<StoredMemoryFile>): Boolean {
            if (failWrites) return false
            snapshots.value = files.toList()
            return true
        }

        override fun observeAll(): Flow<List<StoredMemoryFile>> = snapshots.map { it.toList() }
    }
}
