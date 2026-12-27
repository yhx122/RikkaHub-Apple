package me.rerere.rikkahub.ui.components.ai

import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReasoningLevelPickerTest {
    @Test
    fun selectingLevelReplacesLegacyBooleanAndPreservesOtherConversationSettings() {
        val updated = ConversationConfig(
            providerId = "provider",
            modelId = "model",
            reasoningEnabled = false,
            webSearchEnabled = true,
        ).withReasoningLevel(ReasoningLevel.HIGH)

        assertEquals("provider", updated.providerId)
        assertEquals("model", updated.modelId)
        assertEquals(ReasoningLevel.HIGH, updated.reasoningLevel)
        assertNull(updated.reasoningEnabled)
        assertEquals(true, updated.webSearchEnabled)
    }
}
