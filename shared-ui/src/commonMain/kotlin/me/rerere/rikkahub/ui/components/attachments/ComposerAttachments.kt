package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType

/** Builds message parts in composer order: trimmed text first, then picked attachments in order. */
fun buildUserMessageParts(text: String, documents: List<PickedAttachment>): List<ChatPart> = buildList {
    text.trim().takeIf { it.isNotEmpty() }?.let { add(ChatPart.Text(it)) }
    documents.forEach { add(it.toChatPart()) }
}

internal fun pendingAttachmentAccessibilityLabel(fileName: String): String = "待发送附件：$fileName"

internal fun removeAttachmentAccessibilityLabel(fileName: String): String = "移除附件：$fileName"

internal fun documentAttachmentAccessibilityLabel(fileName: String, action: String): String =
    "$action${attachmentTypeAccessibilityLabel(fileName)}：$fileName"

internal fun attachmentTypeAccessibilityLabel(fileNameOrMimeType: String): String {
    val mimeType = attachmentFallbackMimeType(fileNameOrMimeType)
    return when {
        mimeType.startsWith("image/", ignoreCase = true) -> "图片附件"
        mimeType.startsWith("audio/", ignoreCase = true) -> "音频附件"
        mimeType.startsWith("video/", ignoreCase = true) -> "视频附件"
        mimeType == "application/pdf" -> "PDF 文档附件"
        mimeType == "application/zip" -> "压缩包附件"
        else -> "文档附件"
    }
}
