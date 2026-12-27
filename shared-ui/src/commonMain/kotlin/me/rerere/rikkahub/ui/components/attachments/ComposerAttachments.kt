package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart

/** Builds message parts in composer order: trimmed text first, then picked attachments in order. */
fun buildUserMessageParts(text: String, documents: List<PickedAttachment>): List<ChatPart> = buildList {
    text.trim().takeIf { it.isNotEmpty() }?.let { add(ChatPart.Text(it)) }
    documents.forEach { add(it.toChatPart()) }
}

internal fun pendingAttachmentAccessibilityLabel(fileName: String): String = "待发送附件：$fileName"

internal fun removeAttachmentAccessibilityLabel(fileName: String): String = "移除附件：$fileName"
