package me.rerere.rikkahub.ui.components.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot

class AssistantProfilesPanelTest {
    @Test
    fun saveNormalizationTrimsNameAndPreservesUnknownEnvelopeFields() {
        val snapshot = AssistantConfigSnapshot.decode(
            """{"assistant":{"id":"a","name":"  Research  ","systemPrompt":"","futureAssistant":7},"conversationConfig":{"futureConfig":9},"futureEnvelope":"keep"}""",
        )

        val normalized = assertNotNull(normalizeAssistantProfileForSave(snapshot))
        val root = Json.parseToJsonElement(normalized.encode()).jsonObject

        assertEquals("Research", root["assistant"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("7", root["assistant"]!!.jsonObject["futureAssistant"]!!.jsonPrimitive.content)
        assertEquals("9", root["conversationConfig"]!!.jsonObject["futureConfig"]!!.jsonPrimitive.content)
        assertEquals("keep", root["futureEnvelope"]!!.jsonPrimitive.content)
    }

    @Test
    fun saveNormalizationRejectsBlankNameAndInvalidEditorNumbers() {
        val blankName = AssistantConfigSnapshot.decode("""{"assistant":{"id":"a","name":"   "}}""")
        val badNumber = AssistantConfigSnapshot.decode(
            """{"assistant":{"id":"a","name":"Valid","contextMessageLimit":"invalid"}}""",
        )

        assertNull(normalizeAssistantProfileForSave(blankName))
        assertNull(normalizeAssistantProfileForSave(badNumber))
    }
}
