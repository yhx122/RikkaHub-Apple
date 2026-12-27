package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationCapsuleStagingPathTest {
    @Test
    fun acceptsOnlyLowercaseUuidBatchDirectoryNames() {
        assertEquals(true, ConversationCapsuleStagingPath.isSafeBatchId("01234567-89ab-cdef-0123-456789abcdef"))
        assertEquals(false, ConversationCapsuleStagingPath.isSafeBatchId("../01234567-89ab-cdef-0123-456789abcdef"))
        assertEquals(false, ConversationCapsuleStagingPath.isSafeBatchId("01234567-89AB-CDEF-0123-456789ABCDEF"))
        assertEquals(false, ConversationCapsuleStagingPath.isSafeBatchId("01234567-89ab-cdef-0123-456789abcdef/child"))
        assertEquals(false, ConversationCapsuleStagingPath.isSafeBatchId("not-a-uuid"))
    }
}
