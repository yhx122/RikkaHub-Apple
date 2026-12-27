package me.rerere.rikkahub.ui.components.attachments

/** Rejects remote and non-file references before a platform adapter applies canonical root checks. */
internal fun isLocalAttachmentFileUri(uri: String): Boolean =
    uri.startsWith("file:///") && uri.none { it.code < 0x20 || it.code == 0x7f }

/** Media playback accepts only plain local file URLs, without URL decorations. */
internal fun isSupportedLocalMediaUri(uri: String): Boolean =
    isLocalAttachmentFileUri(uri) && '?' !in uri && '#' !in uri && !uri.contains("\\")
