package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonArray

class AndroidFullBackupRoomRowsMapperTest {
    @Test
    fun absentOptionalMemoryTableProducesAnEmptyTypedPayload() {
        val decoded = AndroidFullBackupSqliteDecodeResult.Valid(emptyList())
        assertEquals(emptyList(), decoded.memoryFiles)
        assertEquals(emptyList(), decoded.favorites)
    }

    @Test
    fun memoryRowsPreserveRoomAssistantPathContentAndTimestamp() {
        val row = AndroidFullBackupMemoryRow(assistantId, "/profile.md", "# Profile\n", 123L)
        assertEquals("$assistantId|/profile.md|# Profile\n|123", "${row.assistantId}|${row.path}|${row.content}|${row.updatedAt}")
    }

    @Test
    fun favoriteRowsPreserveRoomPayloadAndRejectDuplicateUniqueKeys() {
        val favorite = AndroidFullBackupFavoriteRow(
            id = "favorite-1",
            type = "node",
            refKey = "node:$conversationId:$nodeId",
            refJson = "{\"conversationId\":\"$conversationId\",\"nodeId\":\"$nodeId\"}",
            // NodeFavoriteAdapter intentionally stores an empty snapshot_json.
            snapshotJson = "",
            metaJson = "{\"title\":\"Saved\"}",
            createdAt = 12L,
            updatedAt = 13L,
            unknownFields = kotlinx.serialization.json.Json.parseToJsonElement("{\"future_column\":\"kept\"}").jsonObject,
        )

        assertEquals(listOf(favorite), AndroidFullBackupRoomRowsMapper.mapFavorites(listOf(favorite)))
        assertNull(AndroidFullBackupRoomRowsMapper.mapFavorites(listOf(favorite, favorite.copy(id = "favorite-2"))))
        assertNull(AndroidFullBackupRoomRowsMapper.mapFavorites(listOf(favorite, favorite.copy(id = "favorite-2", refKey = " "))))
        assertEquals(
            listOf(favorite, favorite.copy(id = "favorite-2", refKey = "node:$conversationId:other")),
            AndroidFullBackupRoomRowsMapper.mapFavorites(listOf(favorite, favorite.copy(id = "favorite-2", refKey = "node:$conversationId:other"))),
        )
    }

    @Test
    fun joinsUuidIdsWithoutDependingOnLetterCase() {
        val conversation = row(conversationId)
        val node = OriginalMessageNodeRow(
            id = nodeId,
            conversationId = conversationId.uppercase(),
            nodeIndex = 0,
            messagesJson = "[]",
            selectIndex = 0,
        )

        val mapped = AndroidFullBackupRoomRowsMapper.map(listOf(conversation), listOf(node))

        assertEquals(listOf(node), mapped?.single()?.messageNodes)
    }

    @Test
    fun rejectsOrphanedNodesAndCaseOnlyDuplicateConversationIds() {
        val conversation = row(conversationId)
        assertNull(AndroidFullBackupRoomRowsMapper.map(emptyList(), listOf(node(conversationId))))
        assertNull(AndroidFullBackupRoomRowsMapper.map(listOf(conversation, row(conversationId.uppercase())), emptyList()))
    }

    @Test
    fun mapsConversationFolderMetadataIntoTheLosslessConversationPayload() {
        val folderId = "44444444-4444-4444-8444-444444444444"
        val unusedFolderId = "66666666-6666-4666-8666-666666666666"
        val mapped = AndroidFullBackupRoomRowsMapper.map(
            conversations = listOf(row(conversationId).copy(folderId = folderId.uppercase())),
            messageNodes = emptyList(),
            folders = listOf(
                AndroidFullBackupFolderRow(folderId, assistantId, "Research", 3, 42L),
                AndroidFullBackupFolderRow(unusedFolderId, assistantId, "Empty", 1, 41L),
            ),
        )!!.single()

        val folder = assertNotNull(mapped.conversation.unknownFields["androidConversationFolder"]).jsonObject
        assertEquals(folderId, folder.getValue("id").jsonPrimitive.content)
        assertEquals(assistantId, folder.getValue("assistantId").jsonPrimitive.content)
        assertEquals("Research", folder.getValue("name").jsonPrimitive.content)
        assertEquals("3", folder.getValue("sortIndex").jsonPrimitive.content)
        assertEquals("42", folder.getValue("createAt").jsonPrimitive.content)
        val folderCatalog = mapped.conversation.unknownFields.getValue("androidConversationFolders").jsonArray
        assertEquals(listOf("Empty", "Research"), folderCatalog.map { it.jsonObject.getValue("name").jsonPrimitive.content })
    }

    private fun row(id: String) = OriginalConversationEntityRow(
        id = id,
        assistantId = assistantId,
        title = "Test",
        legacyNodesJson = "[]",
        createAtEpochMillis = 1,
        updateAtEpochMillis = 1,
        chatSuggestionsJson = "[]",
        isPinned = false,
        customSystemPrompt = "",
        modeInjectionIdsJson = "[]",
        lorebookIdsJson = "[]",
        workspaceCwd = "",
        folderId = "",
        configJson = "{}",
        preview = "",
    )

    private fun node(conversationId: String) = OriginalMessageNodeRow(
        id = nodeId,
        conversationId = conversationId,
        nodeIndex = 0,
        messagesJson = "[]",
        selectIndex = 0,
    )

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
    }
}
