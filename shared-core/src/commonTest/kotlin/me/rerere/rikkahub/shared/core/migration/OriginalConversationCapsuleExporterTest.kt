package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.put

class OriginalConversationCapsuleExporterTest {
    @Test
    fun exporterImporterRoundTripPreservesAllRowFieldsBranchesUnknownJsonAndAttachmentBytes() = runTest {
        val sourceUrl = "file:///android/data/upload/photo.png"
        val originalRow = row().copy(
            unknownFields = buildJsonObject { put("futureColumn", buildJsonObject { put("retained", true) }) },
        )
        val unknownManifestFields = buildJsonObject { put("futureManifestField", buildJsonObject { put("revision", 3) }) }
        val rawMessages = """[
          {"id":"$messageId1","role":"assistant","parts":[{"type":"image","url":"$sourceUrl","futurePart":{"x":1}}],"futureMessage":{"retained":true}},
          {"id":"$messageId2","role":"assistant","parts":[{"type":"tool","toolCallId":"tool-1","toolName":"sample","input":"{}","output":[{"type":"document","url":"$sourceUrl","fileName":"photo.png","mime":"image/png","unknown":17}]}]}
        ]"""
        val nodes = listOf(OriginalMessageNodeRow(nodeId, conversationId, 0, rawMessages, 1))
        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.export(
                originalRow,
                nodes,
                listOf(OriginalConversationCapsuleAttachmentInput(sourceUrl, "../private photo.png", "image/png", byteArrayOf(4, 5, 6))),
                unknownManifestFields,
            ),
        ).capsule

        val exportedConversationFields = Json.parseToJsonElement(exported.manifestJson)
            .jsonObject.getValue("conversation").jsonObject
        assertFalse(exportedConversationFields.containsKey("unknownFields"))

        val payloadPath = exported.archiveEntries.keys.single()
        assertTrue(payloadPath.startsWith("attachments/"))
        assertEquals(false, payloadPath.contains(".."))
        assertEquals(listOf(4.toByte(), 5.toByte(), 6.toByte()), exported.archiveEntries.getValue(payloadPath).toList())

        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(
            OriginalConversationCapsuleImporter.importCapsule(
                exported.manifestJson,
                exported.archiveEntries,
                ConversationCapsuleFileStore { files ->
                    assertEquals(1, files.size)
                    assertEquals(listOf(4.toByte(), 5.toByte(), 6.toByte()), files.single().bytes.toList())
                    object : ConversationCapsuleStagedFiles {
                        override val replacementUris = mapOf(sourceUrl to "file:///apple/capsule/photo")
                        override suspend fun commit() = Unit
                        override suspend fun rollback() = Unit
                    }
                },
            ),
        ).capsule

        val conversation = imported.conversation
        assertEquals(originalRow.id, conversation.id)
        assertEquals(originalRow.assistantId, conversation.assistantId)
        assertEquals(originalRow.title, conversation.title)
        assertEquals(originalRow.legacyNodesJson, conversation.legacyNodesJson)
        assertEquals(originalRow.createAtEpochMillis, conversation.createAtEpochMillis)
        assertEquals(originalRow.updateAtEpochMillis, conversation.updateAtEpochMillis)
        assertEquals(originalRow.chatSuggestionsJson, conversation.chatSuggestionsJson)
        assertEquals(originalRow.isPinned, conversation.isPinned)
        assertEquals(originalRow.customSystemPrompt, conversation.customSystemPrompt)
        assertEquals(originalRow.modeInjectionIdsJson, conversation.modeInjectionIdsJson)
        assertEquals(originalRow.lorebookIdsJson, conversation.lorebookIdsJson)
        assertEquals(originalRow.workspaceCwd, conversation.workspaceCwd)
        assertEquals(originalRow.folderId, conversation.folderId)
        assertEquals(originalRow.configJson, conversation.configJson)
        assertEquals(originalRow.preview, conversation.preview)
        assertEquals(originalRow.unknownFields, conversation.unknownFields)
        assertEquals(3, imported.unknownManifestFields["futureManifestField"]!!.jsonObject["revision"]!!.jsonPrimitive.content.toInt())
        assertEquals(1, conversation.nodes.single().selectIndex)
        assertEquals(2, conversation.nodes.single().messages.size)
        val alternatives = conversation.nodes.single().messages
        assertEquals(true, alternatives[0]["futureMessage"]!!.jsonObject["retained"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(1, alternatives[0]["parts"]!!.jsonArray.single().jsonObject["futurePart"]!!.jsonObject["x"]!!.jsonPrimitive.content.toInt())
        assertEquals("file:///apple/capsule/photo", alternatives[0]["parts"]!!.jsonArray.single().jsonObject["url"]!!.jsonPrimitive.content)
        val nestedOutput = alternatives[1]["parts"]!!.jsonArray.single().jsonObject["output"]!!.jsonArray.single().jsonObject
        assertEquals("file:///apple/capsule/photo", nestedOutput["url"]!!.jsonPrimitive.content)
        assertEquals(17, nestedOutput["unknown"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun rejectsMissingOrUnreferencedAttachmentBytes() {
        val sourceUrl = "file:///android/data/upload/photo.png"
        val node = OriginalMessageNodeRow(
            nodeId,
            conversationId,
            0,
            """[{"id":"$messageId1","role":"user","parts":[{"type":"image","url":"$sourceUrl"}]}]""",
            0,
        )
        val missing = OriginalConversationCapsuleExporter.export(row(), listOf(node), emptyList())
        assertTrue(assertIs<OriginalConversationCapsuleExportResult.Invalid>(missing).issues.any { it.contains("missing referenced") })

        val unreferenced = OriginalConversationCapsuleExporter.export(
            row(),
            emptyList(),
            listOf(OriginalConversationCapsuleAttachmentInput(sourceUrl, "photo.png", "image/png", byteArrayOf(1))),
        )
        assertTrue(assertIs<OriginalConversationCapsuleExportResult.Invalid>(unreferenced).issues.any { it.contains("unreferenced") })
    }

    private fun row() = OriginalConversationEntityRow(
        id = conversationId,
        assistantId = assistantId,
        title = "capsule row",
        legacyNodesJson = "legacy opaque",
        createAtEpochMillis = 111,
        updateAtEpochMillis = 222,
        chatSuggestionsJson = "[\"next\"]",
        isPinned = true,
        customSystemPrompt = "system prompt",
        modeInjectionIdsJson = "[]",
        lorebookIdsJson = "[]",
        workspaceCwd = "/workspace",
        folderId = "",
        configJson = "{\"futureConfig\":{\"keep\":true}}",
        preview = "preview",
    )

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
        const val messageId1 = "44444444-4444-4444-8444-444444444444"
        const val messageId2 = "55555555-5555-4555-8555-555555555555"
    }
}
