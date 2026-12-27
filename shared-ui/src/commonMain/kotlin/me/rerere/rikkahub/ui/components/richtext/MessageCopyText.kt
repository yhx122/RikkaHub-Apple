package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart

/** Matches the original UIMessage.toText() copy behavior: preserve text verbatim, omit other parts. */
fun ChatMessage.copyTextForClipboard(): String = parts.joinToString(separator = "\n") { part ->
    (part as? ChatPart.Text)?.text.orEmpty()
}
