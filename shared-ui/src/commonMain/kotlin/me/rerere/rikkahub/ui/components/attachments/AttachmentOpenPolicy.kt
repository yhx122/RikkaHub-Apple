package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType

/** Rejects remote and non-file references before a platform adapter applies canonical root checks. */
internal fun isLocalAttachmentFileUri(uri: String): Boolean =
    uri.startsWith("file:///") && uri.none { it.code < 0x20 || it.code == 0x7f }

/** Media playback accepts only plain local file URLs, without URL decorations. */
internal fun isSupportedLocalMediaUri(uri: String): Boolean =
    isLocalAttachmentFileUri(uri) && '?' !in uri && '#' !in uri && !uri.contains("\\")

internal fun isCompatibleLocalMediaType(mimeType: String?, isVideo: Boolean): Boolean {
    val normalized = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    if (normalized.isBlank()) return true
    return if (isVideo) normalized.startsWith("video/") else normalized.startsWith("audio/")
}

/** Routes only known video documents to the native player; other documents keep their file action. */
internal fun isVideoDocumentAttachment(mimeType: String?, fileName: String): Boolean {
    val declared = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    if (declared.startsWith("video/")) return true
    if (declared.isNotEmpty() && declared != "application/octet-stream") return false
    return attachmentFallbackMimeType(fileName).startsWith("video/")
}

/** Routes audio files selected as ordinary documents to the native media player. */
internal fun isAudioDocumentAttachment(mimeType: String?, fileName: String): Boolean {
    val declared = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    if (declared.startsWith("audio/")) return true
    if (declared.isNotEmpty() && declared != "application/octet-stream") return false
    return attachmentFallbackMimeType(fileName).startsWith("audio/")
}

/** Resolves a safe playback type from picker/import metadata or a conservative local extension map. */
internal fun resolveLocalMediaMimeType(mimeType: String?, extension: String, isVideo: Boolean): String? {
    val supplied = mimeType?.substringBefore(';')?.trim()?.lowercase()?.takeIf(String::isNotEmpty)
    val byExtension = when (extension.trimStart('.').lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "mp4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "ogg", "oga", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "mpg", "mpeg" -> "video/mpeg"
        else -> null
    }
    val resolved = supplied ?: byExtension ?: return null
    if (!isCompatibleLocalMediaType(resolved, isVideo)) return null
    val subtype = resolved.substringAfter('/', "")
    if (subtype.isEmpty() || subtype.any { !(it.isLetterOrDigit() || it in "!#$&^_.+-") }) return null
    return resolved
}

internal enum class MediaPlaybackRoute { AVKitPlayer, Unsupported }

internal fun localMediaPlaybackRoute(mimeType: String?, extension: String, isVideo: Boolean): MediaPlaybackRoute =
    if (resolveLocalMediaMimeType(mimeType, extension, isVideo) != null) {
        MediaPlaybackRoute.AVKitPlayer
    } else {
        MediaPlaybackRoute.Unsupported
    }

/** PDFs use the native Quick Look reader; other documents keep the platform share/open path. */
internal fun shouldPreviewPdfDocument(fileName: String): Boolean =
    fileName.substringAfterLast('.', "").equals("pdf", ignoreCase = true)

/** Uses Quick Look for common native preview types; keeps archives and unsupported formats on Share. */
internal fun shouldPreviewDocumentInQuickLook(fileName: String): Boolean =
    attachmentFallbackMimeType(fileName) in QUICK_LOOK_PREVIEW_MIME_TYPES

private val QUICK_LOOK_PREVIEW_MIME_TYPES = setOf(
    "application/pdf",
    "text/plain",
    "text/html",
    "application/rtf",
    "image/png",
    "image/jpeg",
    "image/gif",
    "image/webp",
    "image/heic",
    "image/heif",
    "image/avif",
)

internal enum class DocumentAttachmentActionFailure {
    FileUnavailable,
    NoCompatibleViewer,
    ShareInterfaceUnavailable,
}

internal fun documentAttachmentActionFailureMessage(failure: DocumentAttachmentActionFailure): String = when (failure) {
    DocumentAttachmentActionFailure.FileUnavailable ->
        "附件文件不可用或已超出应用存储范围，请重新添加或导入附件后重试。"
    DocumentAttachmentActionFailure.NoCompatibleViewer ->
        "设备没有可打开此附件的应用，请安装兼容应用后重试。"
    DocumentAttachmentActionFailure.ShareInterfaceUnavailable ->
        "系统分享面板暂不可用，请关闭其他弹窗后重试。"
}
