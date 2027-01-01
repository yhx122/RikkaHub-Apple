package me.rerere.rikkahub.ui.components.chat

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatKeyboardShortcutsTest {
    @Test
    fun `command shortcuts resolve their chat actions`() {
        assertEquals(ChatKeyboardShortcut.NewConversation, resolve(Key.N))
        assertEquals(ChatKeyboardShortcut.OpenHistory, resolve(Key.F))
        assertEquals(ChatKeyboardShortcut.FocusComposer, resolve(Key.L))
    }

    @Test
    fun `ordinary typing and unsupported shortcuts are not captured`() {
        assertNull(resolve(Key.N, meta = false))
        assertNull(resolve(Key.A))
        assertNull(resolve(Key.N, keyDown = false))
        assertNull(resolve(Key.N, control = true))
        assertNull(resolve(Key.N, alt = true))
        assertNull(resolve(Key.N, shift = true))
    }

    private fun resolve(
        key: Key,
        keyDown: Boolean = true,
        meta: Boolean = true,
        control: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
    ) = chatKeyboardShortcut(
        key = key,
        keyDown = keyDown,
        metaPressed = meta,
        controlPressed = control,
        altPressed = alt,
        shiftPressed = shift,
    )
}
