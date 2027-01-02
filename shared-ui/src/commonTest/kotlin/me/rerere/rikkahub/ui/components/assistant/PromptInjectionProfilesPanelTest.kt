package me.rerere.rikkahub.ui.components.assistant

import kotlin.test.Test
import kotlin.test.assertEquals

class PromptInjectionProfilesPanelTest {
    @Test
    fun disabledInjectionCanBeUnlinkedWithoutChangingOtherSelections() {
        val selected = setOf("disabled-mode", "active-mode")

        assertEquals(
            setOf("active-mode"),
            updatePromptInjectionSelection(selected, "disabled-mode", selected = false),
        )
        assertEquals(
            setOf("disabled-mode", "active-mode", "new-mode"),
            updatePromptInjectionSelection(selected, "new-mode", selected = true),
        )
    }
}
