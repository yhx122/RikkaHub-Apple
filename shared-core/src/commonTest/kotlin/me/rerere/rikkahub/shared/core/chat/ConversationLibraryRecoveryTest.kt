package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConversationLibraryRecoveryTest {
    @Test
    fun successfulSavePersistsLibraryAndLastKnownGoodCopyTogether() {
        val library = ConversationLibrary(
            listOf(ChatConversation("one", "assistant", draftText = "kept draft", createdAtEpochMillis = 1)),
            "one",
        )
        val store = RecoverySnapshotStore(emptyMap())

        assertEquals(true, ConversationLibraryRepository(store).save(library))
        val encoded = Json.encodeToString(library)
        assertEquals(encoded, store.read(ConversationLibraryRepository.LIBRARY_KEY))
        assertEquals(encoded, store.read(ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY))
    }

    @Test
    fun restoresHistoricalPrimaryAfterPreservingUnreadableLibrarySnapshot() {
        val corrupt = "{broken library snapshot"
        val legacy = ChatConversation("primary", "assistant", title = "Recovered", createdAtEpochMillis = 1)
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LEGACY_PRIMARY_KEY to Json.encodeToString(legacy),
            ),
        )
        val repository = ConversationLibraryRepository(store)

        val recovered = repository.recoverAfterCorruptLibrary()

        assertEquals(legacy, recovered?.active)
        assertEquals(corrupt, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
        assertEquals(recovered, Json.decodeFromString<ConversationLibrary>(store.read(ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY)!!))
        assertEquals(recovered, repository.load())
    }

    @Test
    fun restoresLastKnownGoodMultiConversationBeforeHistoricalPrimary() {
        val corrupt = "{broken library snapshot"
        val first = ChatConversation("first", "assistant", title = "First", createdAtEpochMillis = 1)
        val second = ChatConversation("second", "assistant", title = "Second", draftText = "keep second draft", createdAtEpochMillis = 2)
        val lastKnownGood = ConversationLibrary(listOf(first, second), "second")
        val legacy = ChatConversation("primary", "assistant", title = "Older single session", createdAtEpochMillis = 3)
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY to Json.encodeToString(lastKnownGood),
                ConversationLibraryRepository.LEGACY_PRIMARY_KEY to Json.encodeToString(legacy),
            ),
        )

        val recovered = ConversationLibraryRepository(store).recoverAfterCorruptLibrary()

        assertEquals(lastKnownGood, recovered)
        assertEquals("second", recovered?.activeId)
        assertEquals("keep second draft", recovered?.active?.draftText)
        assertEquals(corrupt, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
        assertEquals(recovered, ConversationLibraryRepository(store).load())
    }

    @Test
    fun failedLastKnownGoodWriteRollsBackPrimaryAndKeepsCorruptRecoveryCopy() {
        val corrupt = "{broken library snapshot"
        val lastKnownGood = ConversationLibrary(
            listOf(ChatConversation("one", "assistant", createdAtEpochMillis = 1)),
            "one",
        )
        val encodedLastKnownGood = Json.encodeToString(lastKnownGood)
        val legacy = ChatConversation("primary", "assistant", createdAtEpochMillis = 2)
        val legacyEncoded = Json.encodeToString(legacy)
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY to encodedLastKnownGood,
                ConversationLibraryRepository.LEGACY_PRIMARY_KEY to legacyEncoded,
            ),
            failWritesFor = setOf(ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY),
        )

        assertNull(ConversationLibraryRepository(store).recoverAfterCorruptLibrary())
        assertEquals(corrupt, store.read(ConversationLibraryRepository.LIBRARY_KEY))
        assertEquals(corrupt, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
        assertEquals(encodedLastKnownGood, store.read(ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY))
        assertEquals(legacyEncoded, store.read(ConversationLibraryRepository.LEGACY_PRIMARY_KEY))
    }

    @Test
    fun failedPrimaryRestoreWriteLeavesCorruptSnapshotAndGoodBackupUntouched() {
        val corrupt = "{broken library snapshot"
        val good = ConversationLibrary(listOf(ChatConversation("one", "assistant", createdAtEpochMillis = 1)), "one")
        val encodedGood = Json.encodeToString(good)
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY to encodedGood,
            ),
            failWritesFor = setOf(ConversationLibraryRepository.LIBRARY_KEY),
        )

        assertNull(ConversationLibraryRepository(store).recoverAfterCorruptLibrary())
        assertEquals(corrupt, store.read(ConversationLibraryRepository.LIBRARY_KEY))
        assertEquals(corrupt, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
        assertEquals(encodedGood, store.read(ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY))
    }

    @Test
    fun doesNotReplaceDifferentExistingCorruptRecoveryCopy() {
        val corrupt = "{current broken library}"
        val existingRecovery = "{older broken library}"
        val good = ConversationLibrary(listOf(ChatConversation("one", "assistant", createdAtEpochMillis = 1)), "one")
        val store = RecoverySnapshotStore(
            mapOf(
                ConversationLibraryRepository.LIBRARY_KEY to corrupt,
                ConversationLibraryRepository.LAST_KNOWN_GOOD_KEY to Json.encodeToString(good),
                ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY to existingRecovery,
            ),
        )

        assertNull(ConversationLibraryRepository(store).recoverAfterCorruptLibrary())
        assertEquals(corrupt, store.read(ConversationLibraryRepository.LIBRARY_KEY))
        assertEquals(existingRecovery, store.read(ConversationLibraryRepository.CORRUPT_LIBRARY_RECOVERY_KEY))
    }

    private class RecoverySnapshotStore(
        snapshots: Map<String, String>,
        private val failWritesFor: Set<String> = emptySet(),
    ) : ConversationSnapshotStore {
        private val snapshots = snapshots.toMutableMap()

        override fun read(conversationId: String): String? = snapshots[conversationId]

        override fun write(conversationId: String, serializedConversation: String): Boolean {
            if (conversationId in failWritesFor) return false
            snapshots[conversationId] = serializedConversation
            return true
        }

        override fun delete(conversationId: String): Boolean = snapshots.remove(conversationId) != null
    }
}
