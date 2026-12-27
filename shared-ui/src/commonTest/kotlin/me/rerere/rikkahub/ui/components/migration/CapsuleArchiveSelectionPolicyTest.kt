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
}
