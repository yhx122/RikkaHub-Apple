package me.rerere.rikkahub.shared.core.migration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary

/** Rows decoded from the backed-up SQLite database by a platform SQLite boundary. */
data class AndroidFullBackupConversationRows(
    val conversation: OriginalConversationEntityRow,
    val messageNodes: List<OriginalMessageNodeRow>,
)

sealed interface AndroidFullBackupConversationPrepareResult {
    data class Prepared(val conversations: List<PreparedConversationLibraryImport>) : AndroidFullBackupConversationPrepareResult
    data class Invalid(val issues: List<String>, val rollbackFailed: Boolean) : AndroidFullBackupConversationPrepareResult
}

/**
 * Projects platform-decoded Android Room rows into the Apple conversation library. SQLite/WAL
 * decoding stays platform-owned; this shared adapter preserves all raw Android columns and
 * message JSON through the existing capsule importer, and stages referenced private files before
 * returning a batch that can be committed by [ConversationLibraryImportCoordinator].
 */
object AndroidFullBackupConversationImportAdapter {
    suspend fun prepare(
        rows: List<AndroidFullBackupConversationRows>,
        backupFiles: Map<String, ByteArray>,
        filesDirFileUriPrefix: String,
        archiveRootPrefix: String,
        fileStore: ConversationCapsuleFileStore,
        favorites: List<AndroidFullBackupFavoriteRow> = emptyList(),
    ): AndroidFullBackupConversationPrepareResult {
        // UUID text is case-insensitive. A backup can legally serialize the same UUID with
        // different hex casing across rows; treating those as distinct would stage the same
        // attachment twice and later fail when building the conversation library.
        if (rows.map { it.conversation.id.lowercase() }.distinct().size != rows.size) {
            return AndroidFullBackupConversationPrepareResult.Invalid(
                issues = listOf("Android backup contains duplicate conversation IDs"),
                rollbackFailed = false,
            )
        }
        val validatedFavorites = AndroidFullBackupRoomRowsMapper.mapFavorites(favorites)
            ?: return AndroidFullBackupConversationPrepareResult.Invalid(
                issues = listOf("Android backup contains invalid or duplicate favorite rows"),
                rollbackFailed = false,
            )

        val favoritesByConversation = validatedFavorites.asSequence()
            .filter { it.type == "node" || it.type == "message" }
            .mapNotNull { favorite -> favoriteNodeReference(favorite)?.let { it.first to it.second } }
            .groupBy({ it.first.lowercase() }, { it.second.lowercase() })
            .mapValues { (_, nodeIds) -> nodeIds.toSet() }
        val rowsWithFavorites = rows.map { source ->
            val favoriteNodeIds = favoritesByConversation[source.conversation.id.lowercase()].orEmpty()
            if (favoriteNodeIds.isEmpty()) source
            else source.copy(messageNodes = source.messageNodes.map { node ->
                if (node.id.lowercase() !in favoriteNodeIds) node
                else node.copy(unknownFields = JsonObject(node.unknownFields + ("isFavorite" to JsonPrimitive(true))))
            })
        }
        val prepared = mutableListOf<PreparedConversationLibraryImport>()
        val backupEntries = backupFiles.map { (path, bytes) -> AndroidBackupAttachmentEntry(path, bytes) }
        try {
            for (source in rowsWithFavorites) {
                when (val validated = OriginalConversationJsonImporter.validate(source.conversation, source.messageNodes)) {
                    is OriginalConversationImportResult.Invalid -> return invalidAndRollback(validated.issues, prepared)
                    is OriginalConversationImportResult.Valid -> Unit
                }

                val exported = AndroidBackupConversationCapsuleAdapter.exportConversation(
                    conversation = source.conversation,
                    nodes = source.messageNodes,
                    filesDirFileUriPrefix = filesDirFileUriPrefix,
                    archiveRootPrefix = archiveRootPrefix,
                    backupEntries = backupEntries,
                    localFileUrls = source.messageNodes.flatMap { node -> node.fileUrls() }.toSet(),
                )
                val capsule = when (exported) {
                    is OriginalConversationCapsuleExportResult.Invalid -> {
                        return invalidAndRollback(exported.issues, prepared)
                    }
                    is OriginalConversationCapsuleExportResult.Valid -> exported.capsule
                }

                val imported = OriginalConversationCapsuleImporter.importCapsule(
                    manifest = capsule.manifestJson,
                    archiveEntries = capsule.archiveEntries,
                    fileStore = fileStore,
                )
                val importedCapsule = when (imported) {
                    is OriginalConversationCapsuleImportResult.Invalid -> {
                        return invalidAndRollback(imported.issues, prepared)
                    }
                    is OriginalConversationCapsuleImportResult.Valid -> imported.capsule
                }
                val projected = try {
                    importedCapsule.toChatConversation()
                } catch (_: Exception) {
                    val rollbackFailed = rollbackAll(prepared.mapNotNull { it.stagedFiles } + listOfNotNull(importedCapsule.stagedFiles))
                    return AndroidFullBackupConversationPrepareResult.Invalid(
                        issues = listOf("Android backup conversation could not be projected safely"),
                        rollbackFailed = rollbackFailed,
                    )
                }
                prepared += PreparedConversationLibraryImport(projected, importedCapsule.stagedFiles)
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { rollbackAll(prepared.mapNotNull { it.stagedFiles }) }
            throw cancelled
        } catch (_: Exception) {
            return invalidAndRollback(listOf("Android backup conversation data is malformed"), prepared)
        }
        return AndroidFullBackupConversationPrepareResult.Prepared(prepared)
    }

    private fun favoriteNodeReference(favorite: AndroidFullBackupFavoriteRow): Pair<String, String>? {
        val parts = favorite.refKey.split(':', limit = 3)
        if (parts.size != 3 || !parts[0].equals("node", ignoreCase = true)) return null
        val conversationId = parts[1]
        val nodeId = parts[2]
        return (conversationId.takeIf(String::isNotBlank) to nodeId.takeIf(String::isNotBlank))
            .let { (conversation, node) -> if (conversation == null || node == null) null else conversation to node }
    }

    suspend fun import(
        current: ConversationLibrary,
        rows: List<AndroidFullBackupConversationRows>,
        backupFiles: Map<String, ByteArray>,
        filesDirFileUriPrefix: String,
        archiveRootPrefix: String,
        fileStore: ConversationCapsuleFileStore,
        favorites: List<AndroidFullBackupFavoriteRow> = emptyList(),
        persist: suspend (ConversationLibrary) -> Boolean,
    ): AndroidFullBackupConversationImportResult {
        // Room IDs are UUID text and therefore case-insensitive. Match an existing library ID's
        // spelling before handing the batch to the generic coordinator, whose IDs are opaque.
        val existingIdsByCanonicalText = current.conversations.associateBy { it.id.lowercase() }
        val rowsWithCanonicalConflicts = rows.map { source ->
            val sourceId = source.conversation.id
            val existingId = existingIdsByCanonicalText[sourceId.lowercase()]?.id
            if (existingId == null || existingId == sourceId) source
            else source.copy(conversation = source.conversation.copy(id = existingId))
        }
        val preparation = prepare(
            rows = rowsWithCanonicalConflicts,
            backupFiles = backupFiles,
            filesDirFileUriPrefix = filesDirFileUriPrefix,
            archiveRootPrefix = archiveRootPrefix,
            fileStore = fileStore,
            favorites = favorites,
        )
        return when (preparation) {
            is AndroidFullBackupConversationPrepareResult.Invalid ->
                AndroidFullBackupConversationImportResult.Invalid(preparation.issues, preparation.rollbackFailed)
            is AndroidFullBackupConversationPrepareResult.Prepared ->
                AndroidFullBackupConversationImportResult.LibraryImport(
                    ConversationLibraryImportCoordinator.importBatch(current, preparation.conversations, persist = persist),
                )
        }
    }

    private suspend fun invalidAndRollback(
        issues: List<String>,
        prepared: List<PreparedConversationLibraryImport>,
    ): AndroidFullBackupConversationPrepareResult.Invalid =
        AndroidFullBackupConversationPrepareResult.Invalid(issues, rollbackAll(prepared.mapNotNull { it.stagedFiles }))

    private suspend fun rollbackAll(staged: List<ConversationCapsuleStagedFiles>): Boolean {
        var failed = false
        for (files in staged.asReversed()) {
            try {
                files.rollback()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        return failed
    }
}

sealed interface AndroidFullBackupConversationImportResult {
    data class LibraryImport(val result: ConversationLibraryImportResult) : AndroidFullBackupConversationImportResult
    data class Invalid(val issues: List<String>, val rollbackFailed: Boolean) : AndroidFullBackupConversationImportResult
}

private fun OriginalMessageNodeRow.fileUrls(): Set<String> =
    (kotlinx.serialization.json.Json.parseToJsonElement(messagesJson) as? kotlinx.serialization.json.JsonArray)
        .orEmpty()
        .flatMap { message ->
            fun collect(element: kotlinx.serialization.json.JsonElement): Set<String> = when (element) {
                is kotlinx.serialization.json.JsonObject -> buildSet {
                    element.forEach { (key, value) ->
                        if (key == "url" && value is kotlinx.serialization.json.JsonPrimitive && value.isString &&
                            value.content.startsWith("file://")
                        ) add(value.content)
                        addAll(collect(value))
                    }
                }
                is kotlinx.serialization.json.JsonArray -> element.flatMap(::collect).toSet()
                else -> emptySet()
            }
            collect(message)
        }.toSet()
