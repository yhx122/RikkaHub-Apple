package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class OriginalMessageNodeJsonImporterTest {
    @Test
    fun validatesRoomRowsOrdersNodesAndKeepsSelectedAlternativeAndUnknownJson() {
        val result = OriginalMessageNodeJsonImporter.validate(
            conversationId = conversationId,
            rows = listOf(
                row(nodeId2, 1, listOf(message(messageId3, "user", "text", "next"))),
                row(
                    nodeId1,
                    0,
                    listOf(
                        message(messageId1, "assistant", "text", "first"),
                        message(messageId2, "assistant", "future_part", "payload", extra = "kept"),
                    ),
                    selectedIndex = 1,
                ),
            ),
        )

        val valid = assertIs<OriginalMessageNodeImportResult.Valid>(result)
        assertEquals(listOf(nodeId1, nodeId2), valid.nodes.map { it.id })
        assertEquals(1, valid.nodes.first().selectIndex)
        assertEquals(messageId2, valid.nodes.first().selectedMessage?.get("id")?.jsonPrimitive?.content)
        assertEquals(setOf("future_part"), valid.nodes.first().unknownPartTypes)
        assertEquals("kept", valid.nodes.first().messages[1]["parts"]!!.jsonArray[0].jsonObject["extra"]?.jsonPrimitive?.content)
    }

    @Test
    fun rejectsTemporaryChatConversationNodeShapeInsteadOfTreatingItAsRoomRows() {
        val result = OriginalMessageNodeJsonImporter.validate(
            conversationId,
            listOf(row(nodeId1, 0, rawMessages = """{"alternatives":[],"selectedIndex":0}""")),
        )

        val invalid = assertIs<OriginalMessageNodeImportResult.Invalid>(result)
        assertEquals(true, invalid.issues.any { it.contains("not a JSON array") })
    }

    @Test
    fun rejectsWrongConversationReferenceSelectionAndNonUuidMessageIdentity() {
        val result = OriginalMessageNodeJsonImporter.validate(
            conversationId,
            listOf(
                row(
                    nodeId1,
                    0,
                    listOf(message("temporary-message-id", "assistant", "text", "hello")),
                    selectedIndex = 1,
                    conversationRef = otherConversationId,
                ),
            ),
        )

        val invalid = assertIs<OriginalMessageNodeImportResult.Invalid>(result)
        assertEquals(true, invalid.issues.any { it.contains("conversation_id mismatch") })
        assertEquals(true, invalid.issues.any { it.contains("select_index is outside messages") })
        assertEquals(true, invalid.issues.any { it.contains("id is not a UUID string") })
        assertFalse(invalid.issues.any { it.contains("temporary-message-id") })
    }

    @Test
    fun rejectsDuplicateAndGappedNodeOrdering() {
        val result = OriginalMessageNodeJsonImporter.validate(
            conversationId,
            listOf(
                row(nodeId1, 0, listOf(message(messageId1, "user", "text", "one"))),
                row(nodeId2, 2, listOf(message(messageId2, "user", "text", "two"))),
            ),
        )

        val invalid = assertIs<OriginalMessageNodeImportResult.Invalid>(result)
        assertEquals(true, invalid.issues.any { it.contains("node_index sequence has a gap") })
    }

    @Test
    fun duplicateUuidChecksIgnoreHexCaseWithoutEchoingIds() {
        val result = OriginalMessageNodeJsonImporter.validate(
            conversationId,
            listOf(
                row(nodeId1, 0, listOf(message(messageId1, "user", "text", "one"))),
                row(nodeId1.uppercase(), 1, listOf(message(messageId1.uppercase(), "user", "text", "two"))),
            ),
        )

        val invalid = assertIs<OriginalMessageNodeImportResult.Invalid>(result)
        assertEquals(1, invalid.issues.count { it == "duplicate node id" })
        assertEquals(1, invalid.issues.count { it == "duplicate message id" })
        assertFalse(invalid.issues.any { it.contains(nodeId1, ignoreCase = true) })
        assertFalse(invalid.issues.any { it.contains(messageId1, ignoreCase = true) })
    }

    @Test
    fun rejectsBlankPartTypeDiscriminator() {
        val result = OriginalMessageNodeJsonImporter.validate(
            conversationId,
            listOf(row(nodeId1, 0, rawMessages = """[{"id":"$messageId1","role":"user","parts":[{"type":" "}]}]""")),
        )

        val invalid = assertIs<OriginalMessageNodeImportResult.Invalid>(result)
        assertEquals(true, invalid.issues.any { it.contains("blank type discriminator") })
    }

    private fun row(
        id: String,
        index: Int,
        messages: List<String>? = null,
        selectedIndex: Int = 0,
        conversationRef: String = conversationId,
        rawMessages: String? = null,
    ) = OriginalMessageNodeRow(
        id = id,
        conversationId = conversationRef,
        nodeIndex = index,
        messagesJson = rawMessages ?: messages!!.joinToString(prefix = "[", postfix = "]"),
        selectIndex = selectedIndex,
    )

    private fun message(id: String, role: String, partType: String, text: String, extra: String? = null): String {
        val extraField = extra?.let { ",\"extra\":\"$it\"" }.orEmpty()
        return """{"id":"$id","role":"$role","parts":[{"type":"$partType","text":"$text"$extraField}],"createdAt":"2026-12-27T10:00:00"}"""
    }

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val otherConversationId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        const val nodeId1 = "ab222222-2222-4222-8222-222222222222"
        const val nodeId2 = "33333333-3333-4333-8333-333333333333"
        const val messageId1 = "cd444444-4444-4444-8444-444444444444"
        const val messageId2 = "55555555-5555-4555-8555-555555555555"
        const val messageId3 = "66666666-6666-4666-8666-666666666666"
    }
}
