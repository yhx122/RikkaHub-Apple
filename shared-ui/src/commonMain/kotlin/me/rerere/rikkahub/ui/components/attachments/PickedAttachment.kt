package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType

internal const val MAX_PICKED_IMAGE_BYTES = 24 * 1024 * 1024
internal const val MAX_PICKED_DOCUMENT_BYTES = 64 * 1024 * 1024

internal fun isValidPickedImageSize(sizeBytes: Long): Boolean = sizeBytes in 1L..MAX_PICKED_IMAGE_BYTES.toLong()

internal fun isValidPickedAttachmentSize(sizeBytes: Long, mimeType: String): Boolean {
    val normalizedMimeType = mimeType.substringBefore(';').trim()
    val maximumBytes = if (normalizedMimeType.startsWith("image/", ignoreCase = true)) {
        MAX_PICKED_IMAGE_BYTES
    } else {
        MAX_PICKED_DOCUMENT_BYTES
    }
    return sizeBytes in 1L..maximumBytes.toLong()
}

/** Keep a Photos provider's display name while storing only a sanitized, MIME-matched filename. */
internal fun safePhotoAttachmentFileName(suggestedName: String?, extension: String): String {
    val safeName = suggestedName.orEmpty()
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .filter { it.code >= 32 && it.code !in 127..159 }
        .trim()
        .take(120)
        .trimEnd('.', ' ')
        .takeIf(String::isNotBlank)
        ?: "Photo"
    val baseName = (if (safeName.substringAfterLast('.', "").isNotEmpty()) safeName.substringBeforeLast('.') else safeName)
        .trimEnd('.', ' ')
        .takeIf(String::isNotBlank)
        ?: "Photo"
    return "$baseName.$extension"
}

internal fun attachmentPickerFailureMessage(copiedCount: Int, failedCount: Int): String =
    if (copiedCount == 0) {
        "所选附件未能读取或复制到应用存储。请检查文件访问权限和设备空间后重试。"
    } else {
        "$failedCount 个附件未能读取或复制；已添加的附件已保留。请检查设备空间或重新选择失败文件。"
    }

/** Metadata returned only after the user chooses a document in the platform picker. */
data class PickedAttachment(
    val uri: String,
    val fileName: String,
    val mimeType: String,
) {
    /** Platform implementations return a copy in app-private storage, never the source URL. */
    fun toDocumentPart(): ChatPart.Document {
        require(uri.startsWith("file:")) { "Picked document must use an app-private file URI" }
        require(fileName.isNotBlank()) { "Picked document name is missing" }
        require(mimeType.isNotBlank()) { "Picked document MIME type is missing" }
        return ChatPart.Document(uri = uri, fileName = fileName, mimeType = mimeType)
    }

    fun toChatPart(): ChatPart {
        require(uri.startsWith("file:")) { "Picked attachment must use an app-private file URI" }
        require(fileName.isNotBlank()) { "Picked attachment name is missing" }
        require(mimeType.isNotBlank()) { "Picked attachment MIME type is missing" }
        return if (mimeType.startsWith("image/", ignoreCase = true)) {
            ChatPart.Image(uri = uri, mimeType = mimeType)
        } else {
            toDocumentPart()
        }
    }
}
