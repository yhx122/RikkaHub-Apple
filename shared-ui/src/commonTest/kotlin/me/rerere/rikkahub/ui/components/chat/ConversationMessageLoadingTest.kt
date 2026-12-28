package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.chat.ChatRole

class ConversationMessageLoadingTest {
    @Test
    fun initialPendingStateOnlyAppearsForEmptyAssistantDuringGeneration() {
        assertTrue(shouldShowInitialAssistantLoading(ChatRole.ASSISTANT, isGenerating = true, partCount = 0))
        assertFalse(shouldShowInitialAssistantLoading(ChatRole.USER, isGenerating = true, partCount = 0))
        assertFalse(shouldShowInitialAssistantLoading(ChatRole.ASSISTANT, isGenerating = false, partCount = 0))
        assertFalse(shouldShowInitialAssistantLoading(ChatRole.ASSISTANT, isGenerating = true, partCount = 1))
    }
}
