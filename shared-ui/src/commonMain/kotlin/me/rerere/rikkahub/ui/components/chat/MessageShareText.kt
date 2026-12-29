package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart

/** Return the content that can be sent to the platform share sheet. */
internal fun shareableMessageText(text: String): String? = text.takeIf(String::isNotBlank)

/** Keeps Markdown/code source intact and labels attachments whose binary data is not in a text share. */
internal fun shareableMessageText(message: ChatMessage): String? = shareableMessageText(
    message.parts.mapNotNull { part ->
        when (part) {
            is ChatPart.Text -> part.text
            is ChatPart.Image -> "[图片附件${part.mimeType?.let { "：$it" }.orEmpty()}]"
            is ChatPart.Document -> "[文档附件：${part.fileName}]"
            is ChatPart.Audio -> "[音频附件${part.mimeType?.let { "：$it" }.orEmpty()}]"
            is ChatPart.Video -> "[视频附件${part.mimeType?.let { "：$it" }.orEmpty()}]"
            is ChatPart.Reasoning, is ChatPart.Tool -> null
        }
    }.joinToString("\n"),
)

/** Candidate local attachments for a native share sheet; iOS performs the authoritative sandbox check. */
internal fun shareableAttachmentUris(message: ChatMessage): List<String> = message.parts.mapNotNull { part ->
    val uri = when (part) {
        is ChatPart.Image -> part.uri
        is ChatPart.Document -> part.uri
        is ChatPart.Audio -> part.uri
        is ChatPart.Video -> part.uri
        is ChatPart.Text, is ChatPart.Reasoning, is ChatPart.Tool -> null
    } ?: return@mapNotNull null
    uri.takeIf {
        it.startsWith("file:///") &&
            '?' !in it && '#' !in it && '\\' !in it &&
            it.none { char -> char.code < 0x20 || char.code == 0x7f }
    }
}.distinct()
