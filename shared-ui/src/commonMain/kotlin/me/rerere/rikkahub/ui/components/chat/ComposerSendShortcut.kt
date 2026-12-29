package me.rerere.rikkahub.ui.components.chat

/** Cmd+Enter on Apple keyboards and Ctrl+Enter elsewhere; unmodified Enter stays multiline. */
internal fun isComposerSendShortcut(enterPressed: Boolean, controlPressed: Boolean, metaPressed: Boolean): Boolean =
    enterPressed && (controlPressed || metaPressed)

/** Cmd+N on Apple keyboards and Ctrl+N elsewhere. */
internal fun isComposerNewConversationShortcut(keyPressed: Boolean, controlPressed: Boolean, metaPressed: Boolean): Boolean =
    keyPressed && (controlPressed || metaPressed)
