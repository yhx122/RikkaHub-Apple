package me.rerere.rikkahub.ui.components.chat

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent

internal enum class ChatKeyboardShortcut {
    NewConversation,
    OpenHistory,
    FocusComposer,
}

/** Resolves only a plain Command shortcut on key-down, leaving text entry and key-up untouched. */
internal fun chatKeyboardShortcut(
    key: Key,
    keyDown: Boolean,
    metaPressed: Boolean,
    controlPressed: Boolean,
    altPressed: Boolean,
    shiftPressed: Boolean,
): ChatKeyboardShortcut? {
    if (!keyDown || !metaPressed || controlPressed || altPressed || shiftPressed) return null
    return when (key) {
        Key.N -> ChatKeyboardShortcut.NewConversation
        Key.F -> ChatKeyboardShortcut.OpenHistory
        Key.L -> ChatKeyboardShortcut.FocusComposer
        else -> null
    }
}

/** Attach at the chat screen level; callbacks own session creation, history visibility, and focus. */
fun Modifier.chatKeyboardShortcuts(
    onNewConversation: () -> Unit,
    onOpenHistory: () -> Unit,
    onFocusComposer: () -> Unit,
): Modifier = onPreviewKeyEvent { event ->
    val shortcut = chatKeyboardShortcut(
        key = event.key,
        keyDown = event.type == KeyEventType.KeyDown,
        metaPressed = event.isMetaPressed,
        controlPressed = event.isCtrlPressed,
        altPressed = event.isAltPressed,
        shiftPressed = event.isShiftPressed,
    ) ?: return@onPreviewKeyEvent false

    when (shortcut) {
        ChatKeyboardShortcut.NewConversation -> onNewConversation()
        ChatKeyboardShortcut.OpenHistory -> onOpenHistory()
        ChatKeyboardShortcut.FocusComposer -> onFocusComposer()
    }
    true
}
