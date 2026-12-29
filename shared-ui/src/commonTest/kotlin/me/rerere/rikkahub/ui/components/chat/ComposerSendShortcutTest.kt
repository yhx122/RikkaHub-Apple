package me.rerere.rikkahub.ui.components.chat

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComposerSendShortcutTest {
    @Test
    fun sendsWithCommandOrControlEnterOnly() {
        assertTrue(isComposerSendShortcut(enterPressed = true, controlPressed = true, metaPressed = false))
        assertTrue(isComposerSendShortcut(enterPressed = true, controlPressed = false, metaPressed = true))
        assertTrue(isComposerSendShortcut(enterPressed = true, controlPressed = true, metaPressed = true))
        assertFalse(isComposerSendShortcut(enterPressed = true, controlPressed = false, metaPressed = false))
        assertFalse(isComposerSendShortcut(enterPressed = false, controlPressed = true, metaPressed = false))
    }

    @Test
    fun createsConversationWithCommandOrControlNOnly() {
        assertTrue(isComposerNewConversationShortcut(keyPressed = true, controlPressed = true, metaPressed = false))
        assertTrue(isComposerNewConversationShortcut(keyPressed = true, controlPressed = false, metaPressed = true))
        assertFalse(isComposerNewConversationShortcut(keyPressed = true, controlPressed = false, metaPressed = false))
        assertFalse(isComposerNewConversationShortcut(keyPressed = false, controlPressed = true, metaPressed = false))
    }

    @Test
    fun keepsSendAndNewConversationShortcutsDistinct() {
        assertTrue(isComposerSendShortcut(enterPressed = true, controlPressed = false, metaPressed = true))
        assertFalse(isComposerNewConversationShortcut(keyPressed = false, controlPressed = false, metaPressed = true))
        assertFalse(isComposerSendShortcut(enterPressed = false, controlPressed = true, metaPressed = false))
    }
}
