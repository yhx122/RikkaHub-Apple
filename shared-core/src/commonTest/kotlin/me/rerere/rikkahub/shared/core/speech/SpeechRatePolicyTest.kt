package me.rerere.rikkahub.shared.core.speech

import kotlin.test.Test
import kotlin.test.assertEquals

class SpeechRatePolicyTest {
    @Test
    fun rateStepsAreUserControlledAndBounded() {
        assertEquals(0.75f, nextAssistantSpeechRate(1f, -1))
        assertEquals(1.25f, nextAssistantSpeechRate(1f, 1))
        assertEquals(0.75f, nextAssistantSpeechRate(0.75f, -1))
        assertEquals(1.5f, nextAssistantSpeechRate(1.5f, 1))
        assertEquals(1f, nextAssistantSpeechRate(1f, 0))
        assertEquals("朗读速度 125%", assistantSpeechRateLabel(1.25f))
    }
}
