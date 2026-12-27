package me.rerere.rikkahub.ui.components.attachments

import kotlin.test.Test
import kotlin.test.assertEquals

class StagedAttachmentOwnershipTest {
    @Test
    fun removingOnePendingFileKeepsRetainedFilesAndReturnsOnlyRemovedUri() {
        val first = attachment("file:///attachments/first.txt")
        val second = attachment("file:///attachments/second.txt")

        assertEquals(listOf(first.uri), stagedAttachmentUrisToDelete(listOf(first, second), listOf(second)))
    }

    @Test
    fun clearingPendingSetReturnsFilesForComposerCleanup() {
        val first = attachment("file:///attachments/first.txt")
        val second = attachment("file:///attachments/second.txt")

        assertEquals(listOf(first.uri, second.uri), stagedAttachmentUrisToDelete(listOf(first, second), emptyList()))
    }

    @Test
    fun retainedDuplicateUriIsNotDeleted() {
        val duplicate = attachment("file:///attachments/same.txt")

        assertEquals(emptyList(), stagedAttachmentUrisToDelete(listOf(duplicate, duplicate), listOf(duplicate)))
    }

    private fun attachment(uri: String) = PickedAttachment(uri, "file.txt", "text/plain")
}
