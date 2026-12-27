package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class OriginalConversationJsonImporterTest {
    @Test
    fun importsEntityMetadataAndAllNodeAlternativesWithoutMappingLossyFields() {
        val row = conversationRow(
            customSystemPrompt = "  keep exact prompt  ",
            modeInjectionIdsJson = "[\"$modeId\"]",
            lorebookIdsJson = "[\"$lorebookId\"]",
            folderId = defaultFolderId,
            configJson = """{"chatModelId":"$modelId","reasoningLevel":"HIGH","futureField":{"x":1}}""",
        )
        val node = OriginalMessageNodeRow(
            id = nodeId,
            conversationId = conversationId,
            nodeIndex = 0,
            messagesJson = """[
                {"id":"$messageId1","role":"assistant","createdAt":"2026-12-27T10:00:00","parts":[{"type":"tool","approval":"DENIED","toolInput":{"nested":true}}]},
                {"id":"$messageId2","role":"assistant","createdAt":"2026-12-27T10:00:00.123456","parts":[{"type":"future_part","when":{"kept":true}}]}
            ]""".trimIndent(),
            selectIndex = 1,
        )

        val imported = assertIs<OriginalConversationImportResult.Valid>(
            OriginalConversationJsonImporter.validate(row, listOf(node)),
        ).conversation

        assertEquals(row.id, imported.id)
        assertEquals(row.assistantId, imported.assistantId)
        assertEquals(row.createAtEpochMillis, imported.createAtEpochMillis)
        assertEquals(row.updateAtEpochMillis, imported.updateAtEpochMillis)
        assertEquals(row.customSystemPrompt, imported.customSystemPrompt)
        assertEquals(row.modeInjectionIdsJson, imported.modeInjectionIdsJson)
        assertEquals(row.lorebookIdsJson, imported.lorebookIdsJson)
        assertEquals(row.configJson, imported.configJson)
        assertEquals(row.workspaceCwd, imported.workspaceCwd)
        assertEquals(row.folderId, imported.folderId)
        assertEquals(listOf(messageId1, messageId2), imported.nodes.single().messages.map { it.getValue("id").toString().trim('"') })
        assertEquals(1, imported.nodes.single().selectIndex)
        assertEquals(setOf("future_part"), imported.nodes.single().unknownPartTypes)
        assertEquals("[\"$modeId\"]", imported.modeInjectionIdsJson)
    }

    @Test
    fun acceptsEmptyFolderAndEmptyNodeSetWhilePreservingLegacyNodesColumn() {
        val row = conversationRow(folderId = "", legacyNodesJson = "legacy opaque value")
        val imported = assertIs<OriginalConversationImportResult.Valid>(
            OriginalConversationJsonImporter.validate(row, emptyList()),
        ).conversation

        assertEquals("", imported.folderId)
        assertEquals("legacy opaque value", imported.legacyNodesJson)
        assertEquals(emptyList(), imported.nodes)
    }

    @Test
    fun rejectsInvalidEntityReferencesAndMalformedBindingArraysWithoutEchoingValues() {
        val badRow = conversationRow(
            id = "broken-private-id",
            assistantId = "bad-assistant",
            folderId = "bad-folder",
            modeInjectionIdsJson = "[\"bad-injection\"]",
            lorebookIdsJson = "{}",
            chatSuggestionsJson = "[1]",
            configJson = "{broken",
        )
        val result = assertIs<OriginalConversationImportResult.Invalid>(
            OriginalConversationJsonImporter.validate(badRow, emptyList()),
        )

        assertEquals(true, result.issues.any { it.contains("conversation id is not a UUID") })
        assertEquals(true, result.issues.any { it.contains("assistant_id is not a UUID") })
        assertEquals(true, result.issues.any { it.contains("folder_id") })
        assertEquals(true, result.issues.any { it.contains("mode_injection_ids contains a non-UUID") })
        assertEquals(true, result.issues.any { it.contains("lorebook_ids is not a valid JSON array") })
        assertEquals(true, result.issues.any { it.contains("suggestions contains a non-string") })
        assertEquals(true, result.issues.any { it.contains("config is not valid JSON") })
        assertEquals(false, result.issues.any { it.contains("bad-assistant") || it.contains("broken-private-id") })
    }

    @Test
    fun rejectsNodeRowsWhoseConversationReferenceDoesNotMatchEntity() {
        val node = OriginalMessageNodeRow(nodeId, otherConversationId, 0, "[]", 0)
        val result = assertIs<OriginalConversationImportResult.Invalid>(
            OriginalConversationJsonImporter.validate(conversationRow(), listOf(node)),
        )
        assertEquals(true, result.issues.any { it.contains("conversation_id mismatch") })
    }

    @Test
    fun rejectsNonObjectConfigWithoutDiscardingUnknownObjectFields() {
        for (raw in listOf("null", "42", "[]")) {
            assertIs<OriginalConversationImportResult.Invalid>(
                OriginalConversationJsonImporter.validate(conversationRow(configJson = raw), emptyList()),
            )
        }
    }

    private fun conversationRow(
        id: String = conversationId,
        assistantId: String = defaultAssistantId,
        legacyNodesJson: String = "[]",
        chatSuggestionsJson: String = "[\"continue\"]",
        customSystemPrompt: String = "custom",
        modeInjectionIdsJson: String = "[]",
        lorebookIdsJson: String = "[]",
        folderId: String = defaultFolderId,
        configJson: String = "",
    ) = OriginalConversationEntityRow(
        id = id,
        assistantId = assistantId,
        title = "Synthetic fixture",
        legacyNodesJson = legacyNodesJson,
        createAtEpochMillis = 1_798_000_000_123,
        updateAtEpochMillis = 1_798_000_000_456,
        chatSuggestionsJson = chatSuggestionsJson,
        isPinned = true,
        customSystemPrompt = customSystemPrompt,
        modeInjectionIdsJson = modeInjectionIdsJson,
        lorebookIdsJson = lorebookIdsJson,
        workspaceCwd = "/work/project",
        folderId = folderId,
        configJson = configJson,
        preview = "opaque preview",
    )

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val otherConversationId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        const val defaultAssistantId = "22222222-2222-4222-8222-222222222222"
        const val defaultFolderId = "33333333-3333-4333-8333-333333333333"
        const val modeId = "44444444-4444-4444-8444-444444444444"
        const val lorebookId = "55555555-5555-4555-8555-555555555555"
        const val modelId = "66666666-6666-4666-8666-666666666666"
        const val nodeId = "77777777-7777-4777-8777-777777777777"
        const val messageId1 = "88888888-8888-4888-8888-888888888888"
        const val messageId2 = "99999999-9999-4999-8999-999999999999"
    }
}
