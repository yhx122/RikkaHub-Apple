package me.rerere.rikkahub.ui.components.chat

/** Cmd+Enter on Apple keyboards and Ctrl+Enter elsewhere; unmodified Enter stays multiline. */
internal fun isComposerSendShortcut(enterPressed: Boolean, controlPressed: Boolean, metaPressed: Boolean): Boolean =
    enterPressed && (controlPressed || metaPressed)

/** Cmd+N on Apple keyboards and Ctrl+N elsewhere. */
internal fun isComposerNewConversationShortcut(keyPressed: Boolean, controlPressed: Boolean, metaPressed: Boolean): Boolean =
    keyPressed && (controlPressed || metaPressed)

/** Cmd+F on Apple keyboards and Ctrl+F elsewhere; only the modified key-down opens history. */
internal fun isComposerHistoryShortcut(
    keyPressed: Boolean,
    controlPressed: Boolean,
    metaPressed: Boolean,
    keyDown: Boolean,
): Boolean = keyPressed && (controlPressed || metaPressed) && keyDown
