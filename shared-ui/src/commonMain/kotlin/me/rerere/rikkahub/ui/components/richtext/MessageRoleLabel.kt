package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatRole

/** Uses the assistant model name recorded with the message, falling back when it is unavailable. */
fun ChatMessage.messageRoleLabel(): String = when (role) {
    ChatRole.USER -> "你"
    ChatRole.ASSISTANT -> modelNameSnapshot?.takeIf { it.isNotBlank() } ?: "RikkaHub"
    ChatRole.SYSTEM -> "系统"
    ChatRole.TOOL -> "工具"
}
