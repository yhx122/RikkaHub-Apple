package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertFailsWith

class ConversationCapsuleAttachmentLimitsTest {
    @Test
    fun acceptsExactPerFileBatchAndCountBoundaries() {
        ConversationCapsuleAttachmentLimits.validate(
            attachments = listOf(attachment("file:///one", 4), attachment("file:///two", 3)),
            maxAttachmentBytes = 4,
            maxBatchBytes = 7,
            maxAttachmentCount = 2,
        )
    }

    @Test
    fun rejectsPerFileBatchAndCountOverflow() {
        val files = listOf(attachment("file:///one", 4), attachment("file:///two", 4))
        assertFailsWith<IllegalArgumentException> {
            ConversationCapsuleAttachmentLimits.validate(files.take(1), maxAttachmentBytes = 3, maxBatchBytes = 10, maxAttachmentCount = 2)
        }
        assertFailsWith<IllegalArgumentException> {
            ConversationCapsuleAttachmentLimits.validate(files, maxAttachmentBytes = 4, maxBatchBytes = 7, maxAttachmentCount = 2)
        }
        assertFailsWith<IllegalArgumentException> {
            ConversationCapsuleAttachmentLimits.validate(files, maxAttachmentBytes = 4, maxBatchBytes = 10, maxAttachmentCount = 1)
        }
    }

    private fun attachment(sourceUrl: String, size: Int) = ConversationCapsuleAttachment(
        sourceUrl = sourceUrl,
        fileName = sourceUrl.substringAfterLast('/'),
        mediaType = null,
        bytes = ByteArray(size),
    )
}
