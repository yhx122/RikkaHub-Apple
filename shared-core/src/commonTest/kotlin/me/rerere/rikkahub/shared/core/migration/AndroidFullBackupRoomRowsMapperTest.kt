package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AndroidFullBackupRoomRowsMapperTest {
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
