package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Android conversation_folder row linked by ConversationEntity.folderId. */
data class AndroidFullBackupFolderRow(
    val id: String,
    val assistantId: String,
    val name: String,
    val sortIndex: Int,
    val createAt: Long,
)

/** Joins Room conversation and message-node rows using UUID identity semantics. */
object AndroidFullBackupRoomRowsMapper {
    /** Preserves valid Room favorites and rejects rows that violate the table's unique keys. */
    fun mapFavorites(rows: List<AndroidFullBackupFavoriteRow>): List<AndroidFullBackupFavoriteRow>? {
        if (rows.any { it.id.isBlank() || it.type.isBlank() || it.refKey.isBlank() || it.refJson.isBlank() }) return null
        if (rows.map { it.id }.distinct().size != rows.size) return null
        if (rows.map { it.refKey }.distinct().size != rows.size) return null
        return rows
    }

    /** Returns null when IDs are ambiguous or a node references a missing conversation. */
    fun map(
        conversations: List<OriginalConversationEntityRow>,
        messageNodes: List<OriginalMessageNodeRow>,
        folders: List<AndroidFullBackupFolderRow> = emptyList(),
    ): List<AndroidFullBackupConversationRows>? {
        val conversationsById = conversations.associateBy { it.id.lowercase() }
        if (conversationsById.size != conversations.size) return null

        val nodesByConversation = messageNodes.groupBy { it.conversationId.lowercase() }
        if (nodesByConversation.keys.any { it !in conversationsById }) return null

        val foldersById = folders.associateBy { it.id.lowercase() }
        if (foldersById.size != folders.size) return null

        val folderRowsJson = JsonArray(folders.sortedWith(compareBy<AndroidFullBackupFolderRow> { it.sortIndex }.thenBy { it.createAt }.thenBy { it.id }).map(::folderJson))
        return conversations.map { source ->
            val folder = foldersById[source.folderId.lowercase()]
            val conversation = source.copy(unknownFields = JsonObject(source.unknownFields + buildJsonObject {
                // Keep the full Room table snapshot, including folders with no conversation rows.
                put("androidConversationFolders", folderRowsJson)
                if (folder != null && source.folderId.isNotEmpty()) put("androidConversationFolder", folderJson(folder))
            }))
            AndroidFullBackupConversationRows(
                conversation = conversation,
                messageNodes = nodesByConversation[source.id.lowercase()].orEmpty(),
            )
        }
    }

    private fun folderJson(folder: AndroidFullBackupFolderRow) = buildJsonObject {
        put("id", folder.id)
        put("assistantId", folder.assistantId)
        put("name", folder.name)
        put("sortIndex", folder.sortIndex)
        put("createAt", folder.createAt)
    }
}
