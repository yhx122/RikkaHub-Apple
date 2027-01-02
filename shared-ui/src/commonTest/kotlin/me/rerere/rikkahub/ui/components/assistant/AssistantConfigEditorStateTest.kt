package me.rerere.rikkahub.ui.components.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileRepository
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileStore
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AssistantConfigEditorStateTest {
    @Test
    fun skillPickerOnlyChangesInstalledNamesAndPreservesUnknownSnapshotValues() {
        val snapshot = AssistantConfigSnapshot.decode(
            """{"assistant":{"name":"A","enabledSkills":["removed-skill"]},"conversationConfig":{}}""",
        )
        val installedNames = setOf("installed-skill")
        val state = AssistantConfigEditorState.from(snapshot)

        val selected = state.setSkillSelected("installed-skill", true, installedNames)
        val unchangedByUnavailableOption = selected.setSkillSelected("removed-skill", false, installedNames)
        val saved = unchangedByUnavailableOption.applyTo(snapshot)!!
        val savedSkills = Json.parseToJsonElement(saved.encode()).jsonObject["assistant"]!!
            .jsonObject["enabledSkills"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()

        assertEquals(setOf("removed-skill"), state.uninstalledSkillNames(installedNames))
        assertEquals(setOf("installed-skill", "removed-skill"), savedSkills)
        assertEquals(setOf("removed-skill"), unchangedByUnavailableOption.uninstalledSkillNames(installedNames))
    }

    @Test
    fun mapsRoutingFieldsAndKeepsUnknownAndConversationConfigWhenSaved() {
        val source = """{"assistant":{"name":"A","chatModelId":"model-1","workspaceId":"workspace-1","reasoningLevel":"high","maxTokens":500,"mcpServers":["mcp-1"],"customHeaders":[{"name":"X-Tenant","value":"old","futureHeaderField":7}],"customBodies":[{"key":"metadata","value":{"client":"old"},"futureBodyField":8}],"enableWebSearch":true,"enableRecentChatsReference":true,"allowConversationSystemPrompt":true,"enableTimeReminder":true,"timeReminderIntervalMinutes":25,"messageTemplate":"User: {{ message }}","temperature":0.4,"futureAssistant":{"keep":true}},"conversationConfig":{"chatModelId":"model-2","futureConfig":9},"futureEnvelope":"keep"}"""
        val snapshot = AssistantConfigSnapshot.decode(source)
        val state = AssistantConfigEditorState.from(snapshot)

        assertEquals("A", state.name)
        assertEquals("model-1", state.chatModelId)
        assertEquals("workspace-1", state.workspaceId)
        assertEquals(ReasoningLevel.HIGH, state.reasoningLevel)
        assertEquals(setOf("mcp-1"), state.mcpServers)
        assertEquals(listOf("X-Tenant"), state.customHeaders.map { it.name })
        assertEquals("metadata", state.customBodies.single().key)
        assertEquals("{\"client\":\"old\"}", state.customBodies.single().valueJson)
        assertEquals(true, state.enableWebSearch)
        assertEquals(true, state.enableRecentChatsReference)
        assertEquals(true, state.allowConversationSystemPrompt)
        assertEquals("User: {{ message }}", state.messageTemplate)
        assertEquals(true, state.enableTimeReminder)
        assertEquals("25", state.timeReminderIntervalMinutes)

        val edited = state.copy(
            chatModelId = "model-3",
            workspaceId = "workspace-2",
            reasoningLevel = ReasoningLevel.MEDIUM,
            maxTokens = "1200",
            mcpServers = setOf("mcp-2"),
            customHeaders = listOf(state.customHeaders.single().copy(value = "new")),
            customBodies = listOf(state.customBodies.single().copy(valueJson = "{\"client\":\"new\",\"version\":2}")),
            enableRecentChatsReference = false,
            allowConversationSystemPrompt = false,
            messageTemplate = "Input: {{ message }}",
            enableTimeReminder = false,
        ).applyTo(snapshot)!!
        val result = Json.parseToJsonElement(edited.encode()).jsonObject
        val assistant = result["assistant"]!!.jsonObject

        assertEquals("model-3", assistant["chatModelId"]!!.jsonPrimitive.content)
        assertEquals("workspace-2", assistant["workspaceId"]!!.jsonPrimitive.content)
        assertEquals("medium", assistant["reasoningLevel"]!!.jsonPrimitive.content)
        assertEquals("false", assistant["enableRecentChatsReference"]!!.jsonPrimitive.content)
        assertEquals("false", assistant["allowConversationSystemPrompt"]!!.jsonPrimitive.content)
        assertEquals("Input: {{ message }}", assistant["messageTemplate"]!!.jsonPrimitive.content)
        assertEquals("false", assistant["enableTimeReminder"]!!.jsonPrimitive.content)
        assertEquals("25", assistant["timeReminderIntervalMinutes"]!!.jsonPrimitive.content)
        assertEquals("1200", assistant["maxTokens"]!!.jsonPrimitive.content)
        assertEquals("mcp-2", assistant["mcpServers"]!!.jsonArray.single().jsonPrimitive.content)
        val customHeader = assistant["customHeaders"]!!.jsonArray.single().jsonObject
        assertEquals("new", customHeader["value"]!!.jsonPrimitive.content)
        assertEquals("7", customHeader["futureHeaderField"]!!.jsonPrimitive.content)
        val customBody = assistant["customBodies"]!!.jsonArray.single().jsonObject
        assertEquals("{\"client\":\"new\",\"version\":2}", customBody["value"].toString())
        assertEquals("8", customBody["futureBodyField"]!!.jsonPrimitive.content)
        assertEquals("9", result["conversationConfig"]!!.jsonObject["futureConfig"]!!.jsonPrimitive.content)
        assertEquals("keep", result["futureEnvelope"]!!.jsonPrimitive.content)
    }

    @Test
    fun invalidNumbersCannotProduceASavePatch() {
        val state = AssistantConfigEditorState(contextMessageLimit = "not a number")
        assertNull(state.toPatchOrNull())
        assertNull(state.copy(contextMessageLimit = "0", temperature = "not a float").toPatchOrNull())
        assertNull(state.copy(contextMessageLimit = "0", maxTokens = "-1").toPatchOrNull())
        assertNull(state.copy(contextMessageLimit = "0", timeReminderIntervalMinutes = "0").toPatchOrNull())
        assertNull(state.copy(contextMessageLimit = "0", customBodies = listOf(AssistantCustomBodyDraft("key", "{broken"))).toPatchOrNull())
    }

    @Test
    fun savesAndReloadsPromptModelAndLocalToolDefaultsWithoutDroppingProviderOrUnknownTools() {
        val store = MemoryAssistantProfileStore()
        val repository = AssistantProfileRepository(store)
        val source = AssistantConfigSnapshot.decode(
            """{"assistant":{"id":"assistant-a","name":"A","systemPrompt":"old prompt","chatModelId":"model-a","localTools":[{"type":"time_info"},{"type":"future_tool","future":true}],"mcpServers":["mcp-a"]},"conversationConfig":{"providerId":"provider-a","chatModelId":"model-b","futureConfig":7}}""",
        )
        assertEquals(true, repository.create(source))

        val edited = AssistantConfigEditorState.from(repository.load().entries.getValue("assistant-a"))
            .copy(systemPrompt = "new prompt", chatModelId = "")
        assertEquals(true, repository.update("assistant-a", edited.toPatchOrNull()!!))

        val restored = repository.load().entries.getValue("assistant-a")
        val assistant = restored.assistant
        assertEquals("new prompt", assistant["systemPrompt"]!!.jsonPrimitive.content)
        assertEquals(true, assistant["chatModelId"]!!.toString() == "null") // empty selects the global default
        assertEquals(
            setOf("time_info", "future_tool"),
            assistant["localTools"]!!.jsonArray.map { it.jsonObject["type"]!!.jsonPrimitive.content }.toSet(),
        )
        assertEquals("true", assistant["localTools"]!!.jsonArray.single { it.jsonObject["type"]!!.jsonPrimitive.content == "future_tool" }
            .jsonObject["future"]!!.jsonPrimitive.content)
        assertEquals("provider-a", restored.conversationConfig!!["providerId"]!!.jsonPrimitive.content)
        assertEquals("model-b", restored.conversationConfig!!["chatModelId"]!!.jsonPrimitive.content)
        assertEquals("7", restored.conversationConfig!!["futureConfig"]!!.jsonPrimitive.content)
        assertEquals("mcp-a", assistant["mcpServers"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun unavailableAndroidLocalToolsRemainSelectedAndCannotBeChangedInAppleEditor() {
        val original = setOf("time_info", "clipboard", "calendar")

        assertEquals(original, updateAssistantLocalToolSelection(original, "clipboard", selected = false))
        assertEquals(original, updateAssistantLocalToolSelection(original, "tts", selected = true))
        assertEquals(setOf("clipboard", "calendar"), updateAssistantLocalToolSelection(original, "time_info", selected = false))
        assertEquals(original, updateAssistantLocalToolSelection(original - "time_info", "time_info", selected = true))
    }

    private class MemoryAssistantProfileStore(var value: String? = null) : AssistantProfileStore {
        override fun read(): String? = value
        override fun write(serializedCatalog: String): Boolean { value = serializedCatalog; return true }
    }
}
