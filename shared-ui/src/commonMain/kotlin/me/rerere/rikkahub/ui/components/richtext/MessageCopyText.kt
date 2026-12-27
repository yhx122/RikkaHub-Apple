package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart

/** Matches the original UIMessage.toText() copy behavior: preserve text verbatim, omit other parts. */
fun ChatMessage.copyTextForClipboard(): String = parts.joinToString(separator = "\n") { part ->
    (part as? ChatPart.Text)?.text.orEmpty()
}

/** Text rows shown in the selectable copy sheet; empty and whitespace-only parts are omitted. */
fun ChatMessage.copyableTextParts(): List<String> = parts
    .filterIsInstance<ChatPart.Text>()
    .map { it.text }
    .filter { it.isNotBlank() }
