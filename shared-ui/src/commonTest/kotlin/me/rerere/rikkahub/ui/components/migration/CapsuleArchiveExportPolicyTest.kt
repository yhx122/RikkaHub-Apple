package me.rerere.rikkahub.ui.components.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CapsuleArchiveExportPolicyTest {
    @Test
    fun acceptsOnlyNonEmptyArchivesWithinTheExistingSingleArchiveLimit() {
        assertEquals("生成的归档为空", capsuleExportArchiveIssue(0))
        assertEquals("生成的归档为空", capsuleExportArchiveIssue(-1))
        assertNull(capsuleExportArchiveIssue(1))
        assertNull(capsuleExportArchiveIssue(MAX_CAPSULE_ARCHIVE_BYTES))
        assertEquals("归档超过支持的大小限制", capsuleExportArchiveIssue(MAX_CAPSULE_ARCHIVE_BYTES + 1))
    }

    @Test
    fun distinguishesUserCancelledSaveFromSaveFailure() {
        assertTrue(isCapsuleArchiveSaveCancelled(CapsuleArchiveSaveCancelledException()))
        assertFalse(isCapsuleArchiveSaveCancelled(IllegalStateException("write failed")))
    }
}
