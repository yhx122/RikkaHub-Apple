package me.rerere.rikkahub.ui.components.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CapsuleArchiveSelectionPolicyTest {
    @Test
    fun acceptsBoundariesAndRejectsEmptyOversizedAndCumulativeBatches() {
        assertNull(capsuleArchiveSelectionIssue(listOf(1, MAX_CAPSULE_ARCHIVE_BYTES)))
        assertEquals("no archives selected", capsuleArchiveSelectionIssue(emptyList()))
        assertEquals("archive is empty or has an invalid size", capsuleArchiveSelectionIssue(listOf(0)))
        assertEquals("archive exceeds the supported size", capsuleArchiveSelectionIssue(listOf(MAX_CAPSULE_ARCHIVE_BYTES + 1)))
        assertEquals(
            "selected archives exceed the supported total size",
            capsuleArchiveSelectionIssue(listOf(MAX_CAPSULE_ARCHIVE_BYTES, MAX_CAPSULE_ARCHIVE_BYTES)),
        )
    }

    @Test
    fun existingConversationIdsCannotBeSelectedAgain() {
        val existing = setOf("already-imported", "active")
        assertEquals(false, capsuleConversationIsSelectable("already-imported", existing))
        assertEquals(false, capsuleConversationIsSelectable("", existing))
        assertEquals(true, capsuleConversationIsSelectable("new-conversation", existing))
    }

    @Test
    fun bulkSelectionIncludesOnlyNewConversationKeys() {
        assertEquals(
            setOf(4, 8),
            selectableCapsuleReviewKeys(
                listOf(4 to "new-a", 5 to "existing", 8 to "new-b"),
                setOf("existing"),
            ),
        )
    }

    @Test
    fun reviewSummarySeparatesSelectedImportableConflictsAndNonConversationItems() {
        assertEquals(
            CapsuleReviewSelectionSummary(
                selectedCount = 2,
                importableCount = 1,
                conflictCount = 1,
                notDirectlyImportableCount = 1,
            ),
            capsuleReviewSelectionSummary(
                candidates = listOf(4 to "new-a", 5 to "existing", 9 to null),
                existingIds = setOf("existing"),
                selectedKeys = setOf(4, 5),
            ),
        )
    }
}
