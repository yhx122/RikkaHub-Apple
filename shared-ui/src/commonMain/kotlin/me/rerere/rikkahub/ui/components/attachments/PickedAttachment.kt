package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart

internal const val MAX_PICKED_IMAGE_BYTES = 24 * 1024 * 1024

internal fun isValidPickedImageSize(sizeBytes: Long): Boolean = sizeBytes in 1L..MAX_PICKED_IMAGE_BYTES.toLong()

internal fun attachmentPickerFailureMessage(copiedCount: Int, failedCount: Int): String =
    if (copiedCount == 0) {
        "所选附件未能读取或复制到应用存储。请检查文件访问权限和设备空间后重试。"
    } else {
        "$failedCount 个附件未能读取或复制；已添加的附件已保留。请检查设备空间或重新选择失败文件。"
    }

internal fun attachmentFallbackMimeType(fileName: String): String = when (
    fileName.substringAfterLast('.', "").lowercase()
) {
    "txt", "md", "csv" -> "text/plain"
    "json" -> "application/json"
    "xml" -> "application/xml"
    "yaml", "yml" -> "application/yaml"
    "pdf" -> "application/pdf"
    "doc" -> "application/msword"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "heic" -> "image/heic"
    "heif" -> "image/heif"
    "avif" -> "image/avif"
    "mp3" -> "audio/mpeg"
    "wav" -> "audio/wav"
    "mp4" -> "video/mp4"
    "mov" -> "video/quicktime"
    else -> "application/octet-stream"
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
