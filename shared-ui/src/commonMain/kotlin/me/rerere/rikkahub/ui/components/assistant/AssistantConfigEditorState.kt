package me.rerere.rikkahub.ui.components.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.AssistantCustomHeader
import me.rerere.rikkahub.shared.core.assistant.AssistantCustomBody
import me.rerere.rikkahub.shared.core.assistant.AssistantPatch
import me.rerere.rikkahub.shared.core.assistant.PatchField
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel

data class AssistantMcpServerOption(val id: String, val name: String)
data class AssistantSkillOption(val name: String, val description: String)
data class AssistantCustomBodyDraft(val key: String, val valueJson: String)

/** Only time_info is currently connected to an Apple chat tool implementation. */
internal fun isAssistantLocalToolAvailable(wireName: String): Boolean = wireName == "time_info"

/** Keep Android-only selections intact while preventing users from enabling or disabling them here. */
internal fun updateAssistantLocalToolSelection(
    current: Set<String>,
    wireName: String,
    selected: Boolean,
): Set<String> = if (!isAssistantLocalToolAvailable(wireName)) current
else if (selected) current + wireName else current - wireName

data class AssistantConfigEditorState(
    val name: String = "",
    val systemPrompt: String = "",
    val messageTemplate: String = "{{ message }}",
    val chatModelId: String = "",
    val workspaceId: String = "",
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val temperature: String = "",
    val topP: String = "",
    val maxTokens: String = "",
    val contextMessageLimit: String = "0",
    val streamOutput: Boolean = true,
    val enableMemory: Boolean = false,
    val useGlobalMemory: Boolean = false,
    val autoConsolidateMemory: Boolean = true,
    val enableRecentChatsReference: Boolean = false,
    val allowConversationSystemPrompt: Boolean = false,
    val enableTimeReminder: Boolean = false,
    val timeReminderIntervalMinutes: String = "60",
    val enableWebSearch: Boolean = false,
    val mcpServers: Set<String> = emptySet(),
    val localTools: Set<String> = setOf("time_info"),
    val customHeaders: List<AssistantCustomHeader> = emptyList(),
    val customBodies: List<AssistantCustomBodyDraft> = emptyList(),
    val enabledSkills: Set<String> = emptySet(),
) {
    fun setSkillSelected(name: String, selected: Boolean, installedSkillNames: Set<String>): AssistantConfigEditorState {
        if (name !in installedSkillNames) return this
        val next = if (selected) enabledSkills + name else enabledSkills - name
        return if (next == enabledSkills) this else copy(enabledSkills = next)
    }

    fun uninstalledSkillNames(installedSkillNames: Set<String>): Set<String> = enabledSkills - installedSkillNames

    fun toPatchOrNull(): AssistantPatch? {
        val parsedTemperature = temperature.trim().takeIf(String::isNotBlank)?.toFloatOrNull()
        if (temperature.isNotBlank() && parsedTemperature == null) return null
        val parsedTopP = topP.trim().takeIf(String::isNotBlank)?.toFloatOrNull()
        if (topP.isNotBlank() && parsedTopP == null) return null
        val parsedContextLimit = contextMessageLimit.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val parsedMaxTokens = maxTokens.trim().takeIf(String::isNotBlank)?.toIntOrNull()
        if (maxTokens.isNotBlank() && (parsedMaxTokens == null || parsedMaxTokens <= 0)) return null
        val parsedReminderInterval = timeReminderIntervalMinutes.toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val parsedCustomBodies = customBodies.map { body ->
            if (body.key.isBlank()) return null
            val value = runCatching { Json.parseToJsonElement(body.valueJson) }.getOrNull() ?: return null
            AssistantCustomBody(body.key.trim(), value)
        }
        return AssistantPatch(
            name = PatchField.Set(name),
            systemPrompt = PatchField.Set(systemPrompt),
            messageTemplate = PatchField.Set(messageTemplate),
            chatModelId = PatchField.Set(chatModelId.trim().ifBlank { null }),
            workspaceId = PatchField.Set(workspaceId.trim().ifBlank { null }),
            reasoningLevel = PatchField.Set(reasoningLevel),
            temperature = PatchField.Set(parsedTemperature),
            topP = PatchField.Set(parsedTopP),
            maxTokens = PatchField.Set(parsedMaxTokens),
            contextMessageLimit = PatchField.Set(parsedContextLimit),
            streamOutput = PatchField.Set(streamOutput),
            enableMemory = PatchField.Set(enableMemory),
            useGlobalMemory = PatchField.Set(useGlobalMemory),
            autoConsolidateMemory = PatchField.Set(autoConsolidateMemory),
            enableRecentChatsReference = PatchField.Set(enableRecentChatsReference),
            allowConversationSystemPrompt = PatchField.Set(allowConversationSystemPrompt),
            enableTimeReminder = PatchField.Set(enableTimeReminder),
            timeReminderIntervalMinutes = PatchField.Set(parsedReminderInterval),
            enableWebSearch = PatchField.Set(enableWebSearch),
            mcpServers = PatchField.Set(mcpServers),
            localTools = PatchField.Set(localTools),
            customHeaders = PatchField.Set(customHeaders),
            customBodies = PatchField.Set(parsedCustomBodies),
            enabledSkills = PatchField.Set(enabledSkills),
        )
    }

    fun applyTo(snapshot: AssistantConfigSnapshot): AssistantConfigSnapshot? =
        toPatchOrNull()?.let(snapshot::withAssistantPatch)

    companion object {
        fun from(snapshot: AssistantConfigSnapshot): AssistantConfigEditorState {
            val assistant = snapshot.assistant
            return AssistantConfigEditorState(
                name = assistant.string("name").orEmpty(),
                systemPrompt = assistant.string("systemPrompt").orEmpty(),
                messageTemplate = assistant.string("messageTemplate") ?: "{{ message }}",
                chatModelId = assistant.string("chatModelId").orEmpty(),
                workspaceId = assistant.string("workspaceId").orEmpty(),
                reasoningLevel = assistant.string("reasoningLevel")?.let { value ->
                    ReasoningLevel.entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: ReasoningLevel.AUTO
                } ?: ReasoningLevel.AUTO,
                temperature = assistant.string("temperature").orEmpty(),
                topP = assistant.string("topP").orEmpty(),
                maxTokens = assistant.string("maxTokens").orEmpty(),
                contextMessageLimit = assistant.string("contextMessageLimit") ?: "0",
                streamOutput = assistant.boolean("streamOutput") ?: true,
                enableMemory = assistant.boolean("enableMemory") ?: false,
                useGlobalMemory = assistant.boolean("useGlobalMemory") ?: false,
                autoConsolidateMemory = assistant.boolean("autoConsolidateMemory") ?: true,
                enableRecentChatsReference = assistant.boolean("enableRecentChatsReference") ?: false,
                allowConversationSystemPrompt = assistant.boolean("allowConversationSystemPrompt") ?: false,
                enableTimeReminder = assistant.boolean("enableTimeReminder") ?: false,
                timeReminderIntervalMinutes = assistant.string("timeReminderIntervalMinutes") ?: "60",
                enableWebSearch = assistant.boolean("enableWebSearch") ?: false,
                mcpServers = assistant.stringSet("mcpServers"),
                localTools = assistant.localToolNames(),
                customHeaders = assistant.customHeaders(),
                customBodies = assistant.customBodies(),
                enabledSkills = assistant.stringSet("enabledSkills"),
            )
        }
    }
}

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.boolean(name: String): Boolean? = string(name)?.toBooleanStrictOrNull()

private fun JsonObject.stringSet(name: String): Set<String> =
    (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()

private fun JsonObject.localToolNames(): Set<String> =
    (this["localTools"] as? JsonArray)?.mapNotNull { option ->
        (option as? JsonObject)?.get("type")?.let { it as? JsonPrimitive }?.contentOrNull
    }?.toSet() ?: setOf("time_info")

private fun JsonObject.customHeaders(): List<AssistantCustomHeader> =
    (this["customHeaders"] as? JsonArray)?.mapNotNull { value ->
        val header = value as? JsonObject ?: return@mapNotNull null
        val name = header.string("name") ?: return@mapNotNull null
        val content = header.string("value") ?: return@mapNotNull null
        AssistantCustomHeader(name, content)
    }.orEmpty()

private fun JsonObject.customBodies(): List<AssistantCustomBodyDraft> =
    (this["customBodies"] as? JsonArray)?.mapNotNull { value ->
        val body = value as? JsonObject ?: return@mapNotNull null
        val key = body.string("key") ?: return@mapNotNull null
        val content = body["value"] ?: return@mapNotNull null
        AssistantCustomBodyDraft(key, content.toString())
    }.orEmpty()

