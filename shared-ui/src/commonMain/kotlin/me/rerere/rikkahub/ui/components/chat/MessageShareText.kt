package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.ui.components.richtext.copyTextForClipboard

/** Return the content that can be sent to the platform share sheet. */
internal fun shareableMessageText(text: String): String? = text.takeIf(String::isNotBlank)

/** Share only the visible message body, matching Android copy and excluding reasoning/attachments. */
internal fun shareableMessageText(message: ChatMessage): String? = shareableMessageText(message.copyTextForClipboard())
