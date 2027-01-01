package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConversationLibraryRecoveryTest {
    @Test
    fun restoresLegacyPrimaryOnlyAfterPreservingUnreadableLibrarySnapshot() {
        val corrupt = "{broken library snapshot"
        val legacy = ChatConversation("primary", "assistant", title = "Recovered", createdAtEpochMillis = 1)
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LEGACY_PRIMARY_KEY to Json.encodeToString(legacy),
            ),
        )
        val repository = ConversationLibraryRepository(store)

        val recovered = repository.recoverLegacyPrimaryAfterCorruptLibrary()

        assertEquals(legacy, recovered?.active)
        assertEquals(corrupt, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
        assertEquals(recovered, repository.load())
    }

    @Test
    fun failedRecoveryWriteLeavesCorruptLibraryAndLegacyBackupUntouched() {
        val corrupt = "{broken library snapshot"
        val legacy = ChatConversation("primary", "assistant", createdAtEpochMillis = 1)
        val legacyEncoded = Json.encodeToString(legacy)
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LEGACY_PRIMARY_KEY to legacyEncoded,
            ),
            failLibraryWrite = true,
        )

        assertNull(ConversationLibraryRepository(store).recoverLegacyPrimaryAfterCorruptLibrary())
        assertEquals(corrupt, store.read(ConversationLibraryRepository.LIBRARY_KEY))
        assertEquals(corrupt, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
        assertEquals(legacyEncoded, store.read(ConversationLibraryRepository.LEGACY_PRIMARY_KEY))
    }

    private class RecoverySnapshotStore(
        snapshots: Map<String, String>,
        private val failLibraryWrite: Boolean = false,
    ) : ConversationSnapshotStore {
        private val snapshots = snapshots.toMutableMap()

        override fun read(conversationId: String): String? = snapshots[conversationId]

        override fun write(conversationId: String, serializedConversation: String): Boolean {
            if (conversationId == ConversationLibraryRepository.LIBRARY_KEY && failLibraryWrite) return false
            snapshots[conversationId] = serializedConversation
            return true
        }

        override fun delete(conversationId: String): Boolean = snapshots.remove(conversationId) != null
    }
}
