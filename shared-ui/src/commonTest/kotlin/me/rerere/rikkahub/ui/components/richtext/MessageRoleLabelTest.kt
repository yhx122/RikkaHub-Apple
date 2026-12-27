package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatRole
import kotlin.test.Test
import kotlin.test.assertEquals

class MessageRoleLabelTest {
    @Test
    fun assistantShowsRecordedModelNameAndFallsBackWhenMissing() {
        assertEquals("Model X", message(ChatRole.ASSISTANT, "Model X").messageRoleLabel())
        assertEquals("RikkaHub", message(ChatRole.ASSISTANT, " ").messageRoleLabel())
    }

    @Test
    fun nonAssistantRoleLabelsIgnoreAssistantModelSnapshot() {
        assertEquals("你", message(ChatRole.USER, "Model X").messageRoleLabel())
        assertEquals("系统", message(ChatRole.SYSTEM, "Model X").messageRoleLabel())
        assertEquals("工具", message(ChatRole.TOOL, "Model X").messageRoleLabel())
    }

    private fun message(role: ChatRole, modelName: String?) = ChatMessage(
        role = role,
        parts = emptyList(),
        createdAtEpochMillis = 1,
        modelNameSnapshot = modelName,
    )
}
