package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class AssistantConfigSnapshotTest {
    @Test
    fun androidAssistantAndConversationConfigRoundTripKeepsKnownAndUnknownFields() {
        val source = """{
            "assistant": {
                "id": "5ecb9a72-1952-4a48-8d32-5674204150a0",
                "chatModelId": "eb34f370-e369-423b-9a39-0d948bf576a2",
                "name": "Research",
                "systemPrompt": "Use sources",
                "temperature": 0.4,
                "topP": null,
                "contextMessageLimit": 24,
                "streamOutput": true,
                "enableMemory": true,
                "customHeaders": [{"name":"X-Test","value":"stored elsewhere"}],
                "enabledSkills": ["review"],
                "futureAssistantField": {"mode":"preserve","count":2}
            },
            "conversationConfig": {
                "chatModelId": "eb34f370-e369-423b-9a39-0d948bf576a2",
                "reasoningLevel": "high",
                "enableWebSearch": true,
                "builtInSearch": false,
                "mcpServers": ["2ed47c8a-47be-44f8-a7d2-885581dba017"],
                "workspaceId": null,
                "enabledSkills": ["review"],
                "futureConfigField": ["keep", "all"]
            }
        }""".trimIndent()

        val decoded = AssistantConfigSnapshot.decode(source)
        val encoded = Json.parseToJsonElement(decoded.encode()).jsonObject
        val original = Json.parseToJsonElement(source).jsonObject

        assertEquals(original, encoded)
        assertEquals("Research", encoded["assistant"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("high", encoded["conversationConfig"]!!.jsonObject["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals(
            "preserve",
            encoded["assistant"]!!.jsonObject["futureAssistantField"]!!.jsonObject["mode"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun missingAssistantObjectIsRejected() {
        assertFails { AssistantConfigSnapshot.decode("{\"conversationConfig\":{}}") }
    }

    @Test
    fun typedPatchesUpdateOnlyWhitelistedFieldsAndKeepUnknownValues() {
        val source = """{"assistant":{"name":"Research","temperature":0.4,"modeInjectionIds":["old-mode"],"lorebookIds":["old-book"],"customHeaders":[{"name":"X-Tenant","value":"old","futureHeaderField":{"keep":true}}],"futureAssistantField":{"keep":true}},"conversationConfig":{"reasoningLevel":"high","modeInjectionIds":["old-mode"],"lorebookIds":["old-book"],"futureConfigField":"keep"},"futureEnvelope":7}"""
        val original = AssistantConfigSnapshot.decode(source)
        val assistantPatched = original.withAssistantPatch(
            AssistantPatch(
                name = PatchField.Set("Writing"),
                temperature = PatchField.Set(null),
                reasoningLevel = PatchField.Set(ReasoningLevel.HIGH),
                mcpServers = PatchField.Set(setOf("mcp-a", "mcp-b")),
                customHeaders = PatchField.Set(listOf(AssistantCustomHeader("X-Tenant", "tenant-1"))),
                modeInjectionIds = PatchField.Set(setOf("new-mode")),
                lorebookIds = PatchField.Set(setOf("book-a", "book-b")),
            ),
        )
        val configPatched = assistantPatched.withConversationConfigPatch(
            ConversationConfigPatch(
                reasoningLevel = PatchField.Set(ReasoningLevel.MEDIUM),
                enabledSkills = PatchField.Set(setOf("review")),
                modeInjectionIds = PatchField.Set(setOf("conversation-mode")),
                lorebookIds = PatchField.Set(setOf("conversation-book")),
            ),
        )
        val result = Json.parseToJsonElement(configPatched.encode()).jsonObject

        assertEquals("Writing", result["assistant"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("high", result["assistant"]!!.jsonObject["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals(
            setOf("mcp-a", "mcp-b"),
            result["assistant"]!!.jsonObject["mcpServers"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet(),
        )
        assertEquals("X-Tenant", result["assistant"]!!.jsonObject["customHeaders"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("tenant-1", result["assistant"]!!.jsonObject["customHeaders"]!!.jsonArray.single().jsonObject["value"]!!.jsonPrimitive.content)
        assertEquals(
            "true",
            result["assistant"]!!.jsonObject["customHeaders"]!!.jsonArray.single().jsonObject["futureHeaderField"]!!.jsonObject["keep"]!!.jsonPrimitive.content,
        )
        assertEquals("null", result["assistant"]!!.jsonObject["temperature"].toString())
        assertEquals("true", result["assistant"]!!.jsonObject["futureAssistantField"]!!.jsonObject["keep"]!!.jsonPrimitive.content)
        assertEquals("medium", result["conversationConfig"]!!.jsonObject["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals(setOf("new-mode"), result["assistant"]!!.jsonObject["modeInjectionIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals(setOf("book-a", "book-b"), result["assistant"]!!.jsonObject["lorebookIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals(setOf("conversation-mode"), result["conversationConfig"]!!.jsonObject["modeInjectionIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals(setOf("conversation-book"), result["conversationConfig"]!!.jsonObject["lorebookIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals("keep", result["conversationConfig"]!!.jsonObject["futureConfigField"]!!.jsonPrimitive.content)
        assertEquals("7", result["futureEnvelope"]!!.jsonPrimitive.content)
        assertEquals("Research", original.assistant["name"]!!.jsonPrimitive.content)
    }
}
