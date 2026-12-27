package me.rerere.rikkahub.ui.components.speech

import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantMessageSpeechActionTest {
    @Test
    fun speechActionLabelReflectsPlaybackStopAndFailureStates() {
        assertEquals("系统朗读", assistantSpeechActionLabel(speaking = false, failed = false))
        assertEquals("停止朗读", assistantSpeechActionLabel(speaking = true, failed = false))
        assertEquals("系统朗读不可用", assistantSpeechActionLabel(speaking = false, failed = true))
    }
}
