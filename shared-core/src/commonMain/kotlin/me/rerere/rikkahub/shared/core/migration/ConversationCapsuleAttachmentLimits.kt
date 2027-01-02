package me.rerere.rikkahub.shared.core.migration

/** Shared disk-staging bounds for Android and Apple capsule attachment stores. */
object ConversationCapsuleAttachmentLimits {
    const val DEFAULT_MAX_ATTACHMENT_BYTES = 64L * 1024 * 1024
    const val DEFAULT_MAX_BATCH_BYTES = 256L * 1024 * 1024
    const val DEFAULT_MAX_ATTACHMENT_COUNT = 256

    fun validate(
        attachments: List<ConversationCapsuleAttachment>,
        maxAttachmentBytes: Long = DEFAULT_MAX_ATTACHMENT_BYTES,
        maxBatchBytes: Long = DEFAULT_MAX_BATCH_BYTES,
        maxAttachmentCount: Int = DEFAULT_MAX_ATTACHMENT_COUNT,
    ) {
        require(maxAttachmentBytes > 0 && maxBatchBytes > 0 && maxAttachmentCount > 0) {
            "Attachment store limits must be positive"
        }
        require(attachments.size <= maxAttachmentCount) { "Attachment batch exceeds the supported count" }
        require(attachments.map { it.sourceUrl }.distinct().size == attachments.size) {
            "Attachment batch contains duplicate source URLs"
        }

        var totalBytes = 0L
        attachments.forEach { attachment ->
            require(attachment.sourceUrl.startsWith("file://") && !attachment.sourceUrl.contains('\u0000') &&
                attachment.fileName.isNotBlank() && !attachment.fileName.contains('\u0000')
            ) { "Attachment metadata is invalid" }
            val size = attachment.bytes.size.toLong()
            require(size <= maxAttachmentBytes) { "Attachment exceeds the supported size" }
            require(size <= maxBatchBytes - totalBytes) { "Attachment batch exceeds the supported size" }
            totalBytes += size
        }
    }
}
