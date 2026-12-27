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

    fun save(library: ConversationLibrary): Boolean =
        store.write(LIBRARY_KEY, json.encodeToString(library))

    companion object {
        const val LIBRARY_KEY = "conversation-library"
        const val LEGACY_PRIMARY_KEY = "primary"
    }
}
