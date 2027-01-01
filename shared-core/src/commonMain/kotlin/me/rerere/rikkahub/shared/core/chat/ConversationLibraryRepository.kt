package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** Persists the complete library as one atomic platform-owned snapshot. */
class ConversationLibraryRepository(
    private val store: ConversationSnapshotStore,
    private val json: Json = Json,
) {
    fun load(): ConversationLibrary {
        store.read(LIBRARY_KEY)?.let { return json.decodeFromString(it) }

        // The historical chat page saved one conversation under `primary`. Keep that snapshot as
        // a recovery backup and use it to initialize the new library when no index exists yet.
        val legacy = store.read(LEGACY_PRIMARY_KEY)
            ?: return ConversationLibrary(
                listOf(ChatConversation("primary", "default", createdAtEpochMillis = Clock.System.now().toEpochMilliseconds())),
                "primary",
            )
        val conversation = json.decodeFromString<ChatConversation>(legacy)
        require(conversation.id == LEGACY_PRIMARY_KEY) { "Legacy primary snapshot has an unexpected conversation ID" }
        val library = ConversationLibrary(listOf(conversation), conversation.id)
        check(save(library)) { "Could not initialize conversation library" }
        return library
    }

    fun save(library: ConversationLibrary): Boolean {
        val serialized = json.encodeToString(library)
        val previousPrimary = store.read(LIBRARY_KEY)
        if (!store.write(LIBRARY_KEY, serialized)) return false
        if (store.write(LAST_KNOWN_GOOD_KEY, serialized)) return true

        // Both keys form one logical snapshot. Roll the primary value back when its recovery copy
        // cannot be retained, so callers never receive a failed result after silently replacing it.
        if (previousPrimary == null) {
            store.delete(LIBRARY_KEY)
        } else {
            store.write(LIBRARY_KEY, previousPrimary)
        }
        return false
    }

    /**
     * Explicitly restores the historical primary conversation after the library snapshot became
     * unreadable. The bad snapshot is copied to a recovery key before the library key is replaced,
     * so a failed write or a lossy legacy recovery never destroys the only available bytes.
     */
    fun recoverAfterCorruptLibrary(): ConversationLibrary? {
        val corruptSnapshot = store.read(LIBRARY_KEY) ?: return null
        if (runCatching { json.decodeFromString<ConversationLibrary>(corruptSnapshot) }.isSuccess) return null

        val lastKnownGood = store.read(LAST_KNOWN_GOOD_KEY)
            ?.let { encoded -> runCatching { json.decodeFromString<ConversationLibrary>(encoded) }.getOrNull() }
        val recovered = lastKnownGood ?: run {
            val legacySnapshot = store.read(LEGACY_PRIMARY_KEY) ?: return null
            val conversation = runCatching { json.decodeFromString<ChatConversation>(legacySnapshot) }.getOrNull()
                ?.takeIf { it.id == LEGACY_PRIMARY_KEY }
                ?: return null
            runCatching { ConversationLibrary(listOf(conversation), conversation.id) }.getOrNull() ?: return null
        }

        val priorRecovery = store.read(CORRUPT_LIBRARY_RECOVERY_KEY)
        if (priorRecovery == null) {
            if (!store.write(CORRUPT_LIBRARY_RECOVERY_KEY, corruptSnapshot)) return null
        } else if (priorRecovery != corruptSnapshot) {
            // Keep the earlier recovery material intact instead of silently replacing it.
            return null
        }
        return recovered.takeIf(::save)
    }

    companion object {
        const val LIBRARY_KEY = "conversation-library"
        const val LAST_KNOWN_GOOD_KEY = "conversation-library-last-known-good"
        const val LEGACY_PRIMARY_KEY = "primary"
        const val CORRUPT_LIBRARY_RECOVERY_KEY = "conversation-library-corrupt-recovery"
    }
}
