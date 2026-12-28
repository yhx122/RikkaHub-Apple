package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatRole

/** Shows a pending response only before the assistant has emitted its first message part. */
internal fun shouldShowInitialAssistantLoading(role: ChatRole, isGenerating: Boolean, partCount: Int): Boolean =
    role == ChatRole.ASSISTANT && isGenerating && partCount == 0
