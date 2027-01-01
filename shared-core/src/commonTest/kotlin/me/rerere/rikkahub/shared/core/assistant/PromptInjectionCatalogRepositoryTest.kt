package me.rerere.rikkahub.shared.core.assistant

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PromptInjectionCatalogRepositoryTest {
    @Test
    fun decodesAndroidWireValuesSelectsLinkedItemsAndPreservesUnknownJsonOnWrite() = runTest {
        val store = MemoryStore(
            """{
                "modeInjections":[{"type":"mode","id":"mode-a","name":"Mode","enabled":true,"priority":1,"position":"before_system_prompt","content":"mode instruction","injectDepth":4,"role":"user","futureMode":{"keep":true}}],
                "lorebooks":[{"id":"book-a","name":"Book","description":"Description","enabled":true,"entries":[{"type":"regex","id":"entry-a","name":"Entry","enabled":true,"priority":2,"position":"after_system_prompt","content":"lore instruction","injectDepth":3,"role":"assistant","keywords":["dragon"],"useRegex":false,"caseSensitive":false,"scanDepth":2,"constantActive":false,"futureEntry":"keep"}],"futureBook":9}],
                "futureSettings":{"keep":"root"}
            }""",
        )
        val repository = PromptInjectionCatalogRepository(store)

        val selected = assertIs<PromptInjectionCatalogResult.Success>(repository.loadSelected(setOf("mode-a"), setOf("book-a"))).catalog
        assertEquals("before_system_prompt", selected.modeInjections.single().position.wireName())
        assertEquals(PromptInjectionRole.ASSISTANT, selected.lorebooks.single().entries.single().role)
        assertEquals("dragon", selected.lorebooks.single().entries.single().keywords.single())

        val updated = assertIs<PromptInjectionCatalogResult.Success>(repository.upsertModeInjection(selected.modeInjections.single().copy(content = "edited mode")))
        assertEquals("edited mode", updated.catalog.modeInjections.single().content)
        val persisted = Json.parseToJsonElement(store.value!!).jsonObject
        assertEquals("root", persisted["futureSettings"]!!.jsonObject["keep"]!!.jsonPrimitive.content)
        val modeRaw = persisted["modeInjections"]!!.jsonArray.single().jsonObject
        assertTrue(modeRaw["futureMode"]!!.jsonObject["keep"]!!.jsonPrimitive.content.toBoolean())
        val loreRaw = persisted["lorebooks"]!!.jsonArray.single().jsonObject
        assertEquals("9", loreRaw["futureBook"]!!.jsonPrimitive.content)
        assertEquals("keep", loreRaw["entries"]!!.jsonArray.single().jsonObject["futureEntry"]!!.jsonPrimitive.content)
    }

    @Test
    fun invalidRegexDuplicateIdsAndFailedWritesDoNotReplaceStoredCatalog() = runTest {
        val store = MemoryStore()
        val repository = PromptInjectionCatalogRepository(store)
        val invalid = repository.upsertLorebook(
            PromptLorebook(
                "book",
                entries = listOf(PromptInjection.Keyword(id = "entry", useRegex = true, keywords = listOf("["))),
            ),
        )
        assertEquals(PromptInjectionCatalogResult.Reason.INVALID_REGEX, (invalid as PromptInjectionCatalogResult.Failure).reason)

        val duplicate = repository.upsertLorebook(
            PromptLorebook("book", entries = listOf(PromptInjection.Keyword(id = "same"), PromptInjection.Keyword(id = "same"))),
        )
        assertEquals(PromptInjectionCatalogResult.Reason.DUPLICATE_ID, (duplicate as PromptInjectionCatalogResult.Failure).reason)

        store.writeSucceeds = true
        assertIs<PromptInjectionCatalogResult.Success>(repository.upsertModeInjection(PromptInjection.Mode("mode", content = "old")))
        val beforeFailure = store.value
        store.writeSucceeds = false
        val failed = repository.upsertModeInjection(PromptInjection.Mode("mode", content = "new"))
        assertEquals(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED, (failed as PromptInjectionCatalogResult.Failure).reason)
        assertEquals(beforeFailure, store.value)
        val selected = assertIs<PromptInjectionCatalogResult.Success>(repository.loadSelected(setOf("mode"), emptySet()))
        assertEquals("old", selected.catalog.modeInjections.single().content)
    }

    @Test
    fun rejectsOversizedCatalogBeforePersistence() = runTest {
        val store = MemoryStore()
        val repository = PromptInjectionCatalogRepository(store)
        val oversized = PromptLorebook(
            "book",
            entries = listOf(PromptInjection.Keyword(id = "entry", content = "x".repeat(100_001))),
        )
        val result = repository.upsertLorebook(oversized)
        assertEquals(PromptInjectionCatalogResult.Reason.LIMIT_EXCEEDED, (result as PromptInjectionCatalogResult.Failure).reason)
        assertEquals(null, store.value)
    }

    private class MemoryStore(var value: String? = null, var writeSucceeds: Boolean = true) : PromptInjectionCatalogStore {
        override suspend fun read(): String? = value
        override suspend fun write(serializedCatalog: String): Boolean {
            if (!writeSucceeds) return false
            value = serializedCatalog
            return true
        }
    }

    private fun PromptInjectionPosition.wireName(): String = when (this) {
        PromptInjectionPosition.BEFORE_SYSTEM_PROMPT -> "before_system_prompt"
        PromptInjectionPosition.AFTER_SYSTEM_PROMPT -> "after_system_prompt"
        PromptInjectionPosition.TOP_OF_CHAT -> "top_of_chat"
        PromptInjectionPosition.BOTTOM_OF_CHAT -> "bottom_of_chat"
        PromptInjectionPosition.AT_DEPTH -> "at_depth"
    }
}
