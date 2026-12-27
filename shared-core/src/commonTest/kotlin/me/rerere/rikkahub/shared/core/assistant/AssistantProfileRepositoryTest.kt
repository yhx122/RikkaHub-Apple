package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFails
import kotlin.test.assertTrue

class AssistantProfileRepositoryTest {
    @Test
    fun createUpdateSelectAndDeleteFollowAndroidActiveAndLastEntrySemantics() {
        val store = MemoryAssistantProfileStore()
        val repository = AssistantProfileRepository(store)
        assertEquals(null, repository.load().currentAssistantId)

        assertTrue(repository.create(assistant("a", "First")))
        assertTrue(repository.create(assistant("b", "Second")))
        assertEquals(listOf("a", "b"), repository.load().orderedAssistantIds)
        assertEquals("a", repository.load().currentAssistantId) // adding does not change selection

        assertTrue(repository.select("b"))
        assertFalse(repository.select("missing"))
        assertTrue(repository.update("b", AssistantPatch(reasoningLevel = PatchField.Set(ReasoningLevel.HIGH))))
        assertEquals("high", repository.load().entries.getValue("b").assistant["reasoningLevel"]!!.jsonPrimitive.content)

        assertTrue(repository.delete("b"))
        assertEquals("a", repository.load().currentAssistantId) // deleting active falls back to first
        assertFalse(repository.delete("a")) // Android keeps at least one assistant
        assertEquals(listOf("a"), repository.load().orderedAssistantIds)
    }

    @Test
    fun loadNormalizesStaleActiveIdAndPreservesUnknownCatalogAndAssistantFields() {
        val store = MemoryAssistantProfileStore(
            """{"assistantIds":["a"],"activeAssistantId":"deleted","entries":{"a":{"assistant":{"id":"a","name":"A","futureAssistant":{"keep":true}}}},"futureCatalog":{"keep":"yes"}}""",
        )
        val repository = AssistantProfileRepository(store)
        assertEquals("a", repository.load().currentAssistantId)
        assertTrue(repository.update("a", AssistantPatch(name = PatchField.Set("Renamed"))))

        val saved = Json.parseToJsonElement(store.value!!).jsonObject
        assertEquals("yes", saved["futureCatalog"]!!.jsonObject["keep"]!!.jsonPrimitive.content)
        val assistant = saved["entries"]!!.jsonObject["a"]!!.jsonObject["assistant"]!!.jsonObject
        assertEquals("Renamed", assistant["name"]!!.jsonPrimitive.content)
        assertEquals("true", assistant["futureAssistant"]!!.jsonObject["keep"]!!.jsonPrimitive.content)
        assertEquals("a", saved["activeAssistantId"]!!.jsonPrimitive.content)
    }

    @Test
    fun loadRejectsAssistantEntryWhoseEmbeddedIdDoesNotMatchItsCatalogKey() {
        val store = MemoryAssistantProfileStore(
            """{"assistantIds":["a"],"activeAssistantId":"a","entries":{"a":{"assistant":{"id":"other","name":"Wrong"}}}}""",
        )
        assertFails { AssistantProfileRepository(store).load() }
    }

    private fun assistant(id: String, name: String) =
        AssistantConfigSnapshot.decode("""{"assistant":{"id":"$id","name":"$name","future":"kept"}}""")

    private class MemoryAssistantProfileStore(var value: String? = null) : AssistantProfileStore {
        override fun read(): String? = value
        override fun write(serializedCatalog: String): Boolean { value = serializedCatalog; return true }
    }
}
